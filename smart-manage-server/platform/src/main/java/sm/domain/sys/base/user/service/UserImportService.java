package sm.domain.sys.base.user.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.fileartifact.service.FileArtifactService;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.mapper.UserImportReceiptMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.Gender;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.entity.UserImportReceiptEntity;
import sm.domain.sys.base.user.model.enums.UserImportMode;
import sm.domain.sys.base.user.model.enums.UserImportTransactionMode;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.aop.log.BizLog;
import sm.system.excel.ExcelDataRow;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.StorageDigestUtil;

/** 用户 Excel 导入入口；凭据只写入一次性制品，绝不进入业务日志参数。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UserImportService {
    private static final List<String> HEADERS = UserExcelSchema.IMPORT_HEADERS;
    private final ExcelWorkbookService excelWorkbookService;
    private final UserMapper userMapper;
    private final OrgReferenceReader orgReferenceReader;
    private final UserImportTxService importTxService;
    private final FileArtifactService fileArtifactService;
    private final Validator validator;
    private final PasswordPolicyService passwordPolicyService;
    private final UserCacheInvalidator userCacheInvalidator;
    private final UserImportReceiptMapper receipts;
    private final CurrentUserContext currentUserContext;
    private final JsonMapper jsonMapper;

    @AdministratorOnly
    public byte[] template() {
        return excelWorkbookService.write("用户", HEADERS, List.of());
    }

    @BizLog(value = "导入用户", recordRequest = false, recordResponse = false)
    @AdministratorOnly
    public UserImportResultVO importUsers(UUID requestId, MultipartFile file, UserImportMode mode,
            UserImportTransactionMode transactionMode) {
        byte[] content = readAndValidateFile(file);
        String key = requestId.toString();
        var digest = StorageDigestUtil.newSha256();
        digest.update((mode.name() + ":" + transactionMode.name() + ":").getBytes(StandardCharsets.UTF_8));
        String fingerprint = HexFormat.of().formatHex(digest.digest(content));
        Long owner = currentUserContext.getUserId();
        // 在新请求到达时限量清理，独立事务失败不影响原有导入和回查。
        try {
            importTxService.summarizeExpired();
        } catch (RuntimeException exception) {
            log.warn("用户导入历史明细清理失败，异常类型={}", exception.getClass().getName());
        }
        var existing = receipts.find(key);
        if (existing != null) {
            return recover(existing, owner, fingerprint);
        }
        // 格式或预检失败尚未写入任何数据。同一标识的并发请求只有一方能创建回执并执行批次。
        List<ExcelDataRow> rows = excelWorkbookService.read(content, HEADERS);
        ImportPlan plan = buildPlan(rows, mode);
        if (!importTxService.reserve(key, owner, fingerprint, rows.size(), plan.errors())) {
            return recover(receipts.find(key), owner, fingerprint);
        }
        try {
            fileArtifactService.create(FileStoragePurpose.DATA_IMPORT_SOURCE,
                    file.getOriginalFilename() == null ? "用户导入.xlsx" : file.getOriginalFilename(),
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    content, Duration.ofHours(24), null);
        } catch (RuntimeException exception) {
            log.warn("用户导入源文件保存失败，异常类型={}", exception.getClass().getName());
            var result = new UserImportResultVO(false, List.of(), rows.size(), 0, rows.size(),
                    List.of("导入源文件保存失败，未写入用户，请检查存储配置"), List.of(), List.of(), null);
            importTxService.finish(key, result);
            return result;
        }
        List<String> committedRows = new ArrayList<>();
        List<FileArtifactReference> credentialFiles = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        int success = 0;
        List<String> errors = new ArrayList<>(plan.errors());
        boolean atomic = transactionMode == UserImportTransactionMode.ATOMIC;
        if (!atomic || errors.isEmpty()) {
            int batchSize = atomic ? Math.max(1, plan.rows().size()) : 200;
            for (int start = 0; start < plan.rows().size(); start += batchSize) {
                int end = Math.min(start + batchSize, plan.rows().size());
                List<PlannedUserImportRow> batchRows = plan.rows().subList(start, end);
                String rowLabel = formatRowNumbers(batchRows);
                try {
                    String fileName = atomic ? "用户初始密码.xlsx" : credentialFileName(batchRows);
                    var resolved = commitBatch(batchRows, fileName, key, rowLabel, plan.orgByNumber());
                    if (resolved.isEmpty()) {
                        // 本批次可能已经提交。停止执行，保留回执供后续锁内核对，不能按失败结算。
                        return new UserImportResultVO(true, committedRows, rows.size(), success, 0,
                                errors, warnings, List.of(), null);
                    }
                    var execution = resolved.get();
                    committedRows.add(rowLabel);
                    credentialFiles.addAll(execution.credentialFiles());
                    warnings.addAll(execution.warnings());
                    success += end - start;
                } catch (RuntimeException exception) {
                    log.warn("用户导入批次写入失败，请求号={}，行号={}，异常类型={}", key, rowLabel, exception.getClass().getName());
                    errors.add(rowLabel + (exception instanceof UserWriter.OrganizationChanged
                            ? UserWriter.OrganizationChanged.REASON
                            : "写入失败，请核对本批次数据和系统状态"));
                }
            }
        }
        FileArtifactReference errorFile = createErrorFile(errors, warnings);
        var result = new UserImportResultVO(false, committedRows, rows.size(), success, rows.size() - success,
                errors, warnings, credentialFiles, errorFile);
        importTxService.finish(key, result);
        return result;
    }

    @AdministratorOnly
    public UserImportResultVO result(UUID requestId) {
        return recover(receipts.find(requestId.toString()), currentUserContext.getUserId(), null);
    }

    private UserImportResultVO recover(UserImportReceiptEntity receipt, Long owner, String digest) {
        if (receipt == null || !receipt.getOwnerUserId().equals(owner)) {
            throw new BizException(ResultEnum.NOT_FOUND, "尚未找到导入回执，请稍后重试");
        }
        if (digest != null && !receipt.getRequestDigest().equals(digest)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "原导入请求的文件或导入选项不一致，请核对原请求");
        }
        var result = jsonMapper.readValue(receipt.getResultJson(), UserImportResultVO.class);
        if (result.pending() && receipt.getUpdateTime().isBefore(LocalDateTime.now().minusMinutes(15))) {
            result = importTxService.finishInterrupted(receipt.getRequestId());
        }
        // 已领取或正在传输的制品永不重新签发，回查接口本身不占用下载次数。
        var credentials = fileArtifactService.availableForCurrentUser(result.credentialFiles());
        var warnings = new ArrayList<>(result.warnings());
        if (credentials.size() < result.credentialFiles().size()) {
            warnings.add("已领取、传输中或已过期的初始密码文件不再列出。未取得密码时请核对后重置。");
        }
        var report = result.errorFile();
        if (report != null && fileArtifactService.availableForCurrentUser(List.of(report)).isEmpty()) {
            report = null;
        }
        return new UserImportResultVO(result.pending(), result.committedRows(), result.total(), result.success(),
                result.failed(), result.errors(), warnings, credentials, report);
    }

    private ImportPlan buildPlan(List<ExcelDataRow> rows, UserImportMode mode) {
        Map<String, UserEntity> existingByUsername = new HashMap<>();
        Set<String> importedUsernames = new HashSet<>();
        for (ExcelDataRow excelRow : rows) {
            Map<String, String> row = excelRow.values();
            String username = row.getOrDefault(HEADERS.get(0), "").trim();
            if (!username.isBlank()) {
                importedUsernames.add(username);
            }
        }
        if (!importedUsernames.isEmpty()) {
            for (UserEntity entity : userMapper.selectList(new LambdaQueryWrapper<UserEntity>()
                    .select(UserEntity::getId, UserEntity::getUsername, UserEntity::getNumber, UserEntity::getVersion)
                    .in(UserEntity::getUsername, importedUsernames))) {
                existingByUsername.put(entity.getUsername(), entity);
            }
        }
        Map<String, OrgReference> orgByNumber = new HashMap<>();
        for (OrgReference org : orgReferenceReader.findAll()) {
            orgByNumber.put(org.number(), org);
        }
        List<PlannedUserImportRow> plannedRows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Set<String> usernames = new HashSet<>();
        Map<String, Integer> numberRows = new HashMap<>();
        Map<String, Integer> emailRows = new HashMap<>();
        Map<String, Integer> phoneRows = new HashMap<>();
        for (ExcelDataRow excelRow : rows) {
            int rowNumber = excelRow.rowNumber();
            Map<String, String> row = excelRow.values();
            String username = row.getOrDefault(HEADERS.get(0), "").trim();
            String name = row.getOrDefault(HEADERS.get(1), "").trim();
            if (username.isBlank() || name.isBlank()) {
                errors.add("第 " + rowNumber + " 行：登录账号和姓名不能为空");
                continue;
            }
            if (!usernames.add(username)) {
                errors.add("第 " + rowNumber + " 行：登录账号在文件内重复");
                continue;
            }
            UserEntity existing = existingByUsername.get(username);
            if (mode == UserImportMode.CREATE_ONLY && existing != null) {
                errors.add("第 " + rowNumber + " 行：登录账号已存在");
                continue;
            }
            if (mode == UserImportMode.UPDATE_ONLY && existing == null) {
                errors.add("第 " + rowNumber + " 行：登录账号不存在");
                continue;
            }
            UserSaveForm form = new UserSaveForm();
            form.setUsername(username);
            form.setName(name);
            String number = row.getOrDefault(HEADERS.get(2), "").trim();
            form.setNumber(number.isBlank() ? existing == null ? username : existing.getNumber() : number);
            String normalizedEmail = UserLifecyclePolicy.normalizeEmail(row.get(HEADERS.get(3)));
            String normalizedPhone = UserLifecyclePolicy.normalizePhone(row.get(HEADERS.get(4)));
            form.setEmail(normalizedEmail);
            form.setPhone(normalizedPhone);
            String gender = row.getOrDefault(HEADERS.get(5), "");
            if (!gender.isBlank() && !"MALE".equals(gender) && !"FEMALE".equals(gender)) {
                errors.add("第 " + rowNumber + " 行：性别只能填写 MALE、FEMALE 或留空");
                continue;
            }
            form.setGender(gender.isBlank() ? null : Gender.valueOf(gender));
            try {
                // 先剔除已知不可写行，避免分批模式中同批的其他用户一起回滚。提交时仍需锁后复核。
                UserLifecyclePolicy.checkSave(form, existing);
                String birthday = row.getOrDefault(HEADERS.get(6), "");
                form.setBirthday(birthday.isBlank() ? null : LocalDate.parse(birthday));
                form.setAssignments(UserAssignmentExcel.parse(row, orgByNumber));
            } catch (DateTimeParseException exception) {
                errors.add("第 " + rowNumber + " 行：生日必须为有效日期，格式为 yyyy-MM-dd");
                continue;
            } catch (BizException exception) {
                errors.add("第 " + rowNumber + " 行：" + exception.getMessage());
                continue;
            }
            Credential credential = null;
            if (existing == null) {
                String password = passwordPolicyService.generate(username);
                form.setPassword(password);
                credential = new Credential(username, name, password);
            } else {
                form.setId(existing.getId());
                form.setVersion(existing.getVersion());
            }
            Set<ConstraintViolation<UserSaveForm>> violations = validator.validate(form);
            if (!violations.isEmpty()) {
                String message = violations.stream().map(ConstraintViolation::getMessage).sorted()
                        .collect(java.util.stream.Collectors.joining("；"));
                errors.add("第 " + rowNumber + " 行：" + message);
                continue;
            }
            boolean duplicate = reportDuplicateBusinessKey(numberRows, form.getNumber(), rowNumber, "工号", errors)
                    | reportDuplicateBusinessKey(emailRows, normalizedEmail, rowNumber, "邮箱", errors)
                    | reportDuplicateBusinessKey(phoneRows, normalizedPhone, rowNumber, "手机号", errors);
            if (duplicate) {
                continue;
            }
            numberRows.put(form.getNumber(), rowNumber);
            if (normalizedEmail != null) {
                emailRows.put(normalizedEmail, rowNumber);
            }
            if (normalizedPhone != null) {
                phoneRows.put(normalizedPhone, rowNumber);
            }
            plannedRows.add(new PlannedUserImportRow(rowNumber, form, credential));
        }
        if (plannedRows.isEmpty()) {
            return new ImportPlan(plannedRows, errors, orgByNumber);
        }
        // 行号索引已经持有所有有效导入键，直接用于批量查询。并发写入仍由数据库唯一约束校验。
        List<UserEntity> conflicts = userMapper.selectImportConflicts(numberRows.keySet(), emailRows.keySet(), phoneRows.keySet());
        return new ImportPlan(removeDatabaseConflicts(plannedRows, conflicts, errors), errors, orgByNumber);
    }

    private List<PlannedUserImportRow> removeDatabaseConflicts(List<PlannedUserImportRow> plannedRows,
            List<UserEntity> conflicts, List<String> errors) {
        Map<String, Long> numberOwners = new HashMap<>();
        Map<String, Long> emailOwners = new HashMap<>();
        Map<String, Long> phoneOwners = new HashMap<>();
        for (UserEntity entity : conflicts) {
            numberOwners.put(entity.getNumber(), entity.getId());
            String email = UserLifecyclePolicy.normalizeEmail(entity.getEmail());
            String phone = UserLifecyclePolicy.normalizePhone(entity.getPhone());
            if (email != null) {
                emailOwners.put(email, entity.getId());
            }
            if (phone != null) {
                phoneOwners.put(phone, entity.getId());
            }
        }
        List<PlannedUserImportRow> accepted = new ArrayList<>();
        for (PlannedUserImportRow plannedRow : plannedRows) {
            UserSaveForm form = plannedRow.form();
            String conflictField = null;
            if (ownedByAnother(numberOwners.get(form.getNumber()), form.getId())) {
                conflictField = "工号";
            } else if (ownedByAnother(emailOwners.get(form.getEmail()), form.getId())) {
                conflictField = "邮箱";
            } else if (ownedByAnother(phoneOwners.get(form.getPhone()), form.getId())) {
                conflictField = "手机号";
            }
            if (conflictField == null) {
                accepted.add(plannedRow);
            } else {
                errors.add("第 " + plannedRow.sourceRowNumber() + " 行：" + conflictField + "已存在");
            }
        }
        return accepted;
    }

    private static boolean ownedByAnother(Long ownerId, Long userId) {
        return ownerId != null && !ownerId.equals(userId);
    }

    private boolean reportDuplicateBusinessKey(Map<String, Integer> firstRows, String value, int rowNumber,
            String fieldName, List<String> errors) {
        if (value == null) {
            return false;
        }
        Integer firstRow = firstRows.get(value);
        if (firstRow == null) {
            return false;
        }
        errors.add("第 " + rowNumber + " 行：" + fieldName + "与第 " + firstRow + " 行重复");
        return true;
    }

    private byte[] readAndValidateFile(MultipartFile file) {
        String name = file.getOriginalFilename();
        if (name == null || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".xlsx")) {
            throw new BizException(ResultEnum.PARAM_ERROR, "只支持 .xlsx 文件");
        }
        if (file.getSize() <= 0 || file.getSize() > 20L * 1024 * 1024) {
            throw new BizException(ResultEnum.PARAM_ERROR, "导入文件必须在 20MB 以内");
        }
        try {
            return file.getBytes();
        } catch (IOException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "读取导入文件失败");
        }
    }

    private PreparedFileArtifact prepareCredentialFile(List<PlannedUserImportRow> plannedRows, String fileName) {
        List<Credential> created = plannedRows.stream().map(PlannedUserImportRow::credential)
                .filter(java.util.Objects::nonNull).toList();
        if (created.isEmpty()) {
            return null;
        }
        List<? extends List<?>> rows = created.stream()
                .map(item -> List.of(item.username(), item.name(), item.password())).toList();
        byte[] content = excelWorkbookService.write("初始密码", List.of("登录账号", "姓名", "初始密码"), rows);
        return fileArtifactService.prepare(FileStoragePurpose.ONE_TIME_CREDENTIAL, fileName,
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content, Duration.ofHours(1), 1);
    }

    private Optional<BatchExecution> commitBatch(List<PlannedUserImportRow> plannedRows, String fileName,
            String requestId, String rowLabel, Map<String, OrgReference> preflightOrgs) {
        PreparedFileArtifact prepared = prepareCredentialFile(plannedRows, fileName);
        UserImportTxService.BatchCommitResult committed;
        try {
            committed = importTxService.commitBatch(plannedRows.stream().map(PlannedUserImportRow::form).toList(), prepared, requestId, rowLabel, preflightOrgs);
        } catch (RuntimeException exception) {
            // 提交响应丢失并不能证明事务回滚，须先核实数据库回执，再决定是否可删除物理制品。
            UserImportResultVO checkpoint;
            try {
                checkpoint = importTxService.inspectCommit(requestId);
            } catch (RuntimeException lookupFailure) {
                // 无法确定是否已登记时不能删除凭据。仅以路径摘要定位可能未登记的文件。
                String keyHash = prepared == null ? null : StorageDigestUtil.objectKeyHash(prepared.stored().getStoredPath());
                log.error("用户导入批次提交待核对，请求号={}，行号={}，keyHash={}，提交异常类型={}，回查异常类型={}",
                        requestId, rowLabel, keyHash, exception.getClass().getName(), lookupFailure.getClass().getName());
                return Optional.empty();
            }
            if (checkpoint.committedRows().contains(rowLabel)) {
                var committedFiles = checkpoint.credentialFiles();
                return Optional.of(new BatchExecution(prepared == null ? List.of() : List.of(committedFiles.getLast()),
                        List.of(rowLabel + "已提交，展示缓存将在过期后重建")));
            }
            if (prepared != null) {
                fileArtifactService.discardQuietly(prepared, exception);
            }
            throw exception;
        }
        List<String> warnings = refreshAfterCommit(plannedRows, committed);
        return Optional.of(new BatchExecution(committed.credentialFile() == null
                ? List.of()
                : List.of(committed.credentialFile()), warnings));
    }

    /** 数据库提交结果已经确定；展示缓存刷新失败只形成警告，不能把已提交批次改报为写入失败。 */
    private List<String> refreshAfterCommit(List<PlannedUserImportRow> plannedRows,
            UserImportTxService.BatchCommitResult committed) {
        List<PlannedUserImportRow> failedRows = new ArrayList<>();
        for (int index = 0; index < plannedRows.size(); index++) {
            PlannedUserImportRow plannedRow = plannedRows.get(index);
            Long userId = committed.savedIds().get(index);
            try {
                userCacheInvalidator.refreshUsers(List.of(userId));
            } catch (RuntimeException exception) {
                failedRows.add(plannedRow);
                log.warn("用户导入记录已提交，但用户展示缓存刷新失败: row={}, userId={}, errorType={}",
                        plannedRow.sourceRowNumber(), userId, exception.getClass().getName());
            }
        }
        if (failedRows.isEmpty()) {
            return List.of();
        }
        return List.of(formatRowNumbers(failedRows)
                + "已写入成功，但用户展示缓存刷新失败；缓存将在过期后按数据库状态重建");
    }

    private String formatRowNumbers(List<PlannedUserImportRow> plannedRows) {
        List<String> ranges = new ArrayList<>();
        int rangeStart = plannedRows.getFirst().sourceRowNumber();
        int previous = rangeStart;
        for (int index = 1; index < plannedRows.size(); index++) {
            int current = plannedRows.get(index).sourceRowNumber();
            if (current != previous + 1) {
                ranges.add(formatRowRange(rangeStart, previous));
                rangeStart = current;
            }
            previous = current;
        }
        ranges.add(formatRowRange(rangeStart, previous));
        return "第" + String.join("、", ranges) + "行";
    }

    private String credentialFileName(List<PlannedUserImportRow> plannedRows) {
        int first = plannedRows.getFirst().sourceRowNumber();
        int last = plannedRows.getLast().sourceRowNumber();
        String range = first == last ? "第" + first + "行" : "第" + first + "至" + last + "行";
        return "用户初始密码-" + range + ".xlsx";
    }

    private String formatRowRange(int first, int last) {
        return first == last ? String.valueOf(first) : first + "至" + last;
    }

    private FileArtifactReference createErrorFile(List<String> errors, List<String> warnings) {
        if (errors.isEmpty()) {
            return null;
        }
        // 报告是可选制品，生成失败时仍返回逐行错误、已提交批次数量和一次性凭据引用。
        try {
            List<List<String>> rows = errors.stream().map(List::of).toList();
            byte[] content = excelWorkbookService.write("导入错误", List.of("错误"), rows);
            return fileArtifactService.create(FileStoragePurpose.DATA_IMPORT_ERROR, "用户导入错误报告.xlsx",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content, Duration.ofHours(24), null);
        } catch (RuntimeException exception) {
            log.warn("用户导入错误报告生成失败，错误条数={}，异常类型={}", errors.size(), exception.getClass().getName());
            warnings.add("错误报告生成失败，请查看本次导入的错误明细");
            return null;
        }
    }

    private record Credential(String username, String name, String password) {
    }

    private record PlannedUserImportRow(int sourceRowNumber, UserSaveForm form, Credential credential) {
    }

    private record ImportPlan(List<PlannedUserImportRow> rows, List<String> errors, Map<String, OrgReference> orgByNumber) {
    }

    private record BatchExecution(List<FileArtifactReference> credentialFiles, List<String> warnings) {
    }
}
