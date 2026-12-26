package sm.domain.sys.base.user.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserExportForm;
import sm.domain.sys.base.user.model.vo.UserAssignmentVO;
import sm.domain.sys.base.user.model.vo.UserExportResultVO;
import sm.system.aop.log.BizLog;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.storage.FileStoragePurpose;

/** 用户 Excel 导出入口，负责导出查询、字段组装和结果制品。 */
@Service
@RequiredArgsConstructor
public class UserExportService {

    private final UserMapper userMapper;
    private final UserAssignmentLoader assignmentLoader;
    private final OrgReferenceReader orgReferenceReader;
    private final ExcelWorkbookService excelWorkbookService;
    private final FileArtifactGateway fileArtifactGateway;

    @BizLog("导出用户")
    @AdministratorOnly
    public UserExportResultVO export(UserExportForm form) {
        UserListQuery query = UserListQuery.from(form, orgReferenceReader);
        Page<UserEntity> result = userMapper.selectScopedPage(new Page<>(1, 10_001),
                query.keyword(), query.orgIds(), query.unassigned(), form.getIds(), query.conditions());
        List<UserEntity> entities = result.getRecords();
        if (result.getTotal() > 10_000) {
            throw new BizException(ResultEnum.PARAM_ERROR, "单次最多导出 10000 个用户");
        }
        Map<Long, List<UserAssignmentVO>> assignments = assignmentLoader.findByUserIds(
                entities.stream().map(UserEntity::getId).toList(), null);
        List<String> headers = switch (form.getLayout()) {
            case IMPORT_TEMPLATE -> UserExcelSchema.IMPORT_HEADERS;
            case EXPORT_TEMPLATE -> UserExcelSchema.EXPORT_HEADERS;
        };
        List<List<?>> rows = new ArrayList<>();
        int reserved = 0;
        int unavailable = 0;
        for (UserEntity entity : entities) {
            var userAssignments = assignments.getOrDefault(entity.getId(), List.of());
            if (form.getLayout() == DataExportLayout.IMPORT_TEMPLATE) {
                if (UserConstant.SUPER_ADMIN.equals(entity.getUsername())) {
                    reserved++;
                    continue;
                }
                // 回导会整体替换任职，只删除无效兼职会让原授权随回导丢失，必须排除整行。
                if (userAssignments.stream().anyMatch(item -> Boolean.FALSE.equals(item.getEnabled())
                        || Boolean.TRUE.equals(item.getArchived()))) {
                    unavailable++;
                    continue;
                }
            }
            rows.add(exportRow(entity, userAssignments, form.getLayout()));
        }
        String warning = reserved + unavailable == 0
                ? null
                : "回导模板已排除管理员 " + reserved + " 人、含停用或封存任职的用户 " + unavailable + " 人。如需全部资料，请按完整模板导出。";
        if (rows.isEmpty() && warning != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "没有可回导的用户。" + warning);
        }
        byte[] content = excelWorkbookService.write("用户", headers, rows);
        var artifact = fileArtifactGateway.create(FileStoragePurpose.DATA_EXPORT_RESULT, exportFileName(form.getLayout()),
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content,
                Duration.ofHours(24), null);
        return new UserExportResultVO(artifact, warning);
    }

    private List<?> exportRow(UserEntity entity, List<UserAssignmentVO> assignments, DataExportLayout layout) {
        String orgNames = assignments.stream().map(item -> item.getOrg().getName()).collect(Collectors.joining(";"));
        String positions = assignments.stream().map(UserAssignmentVO::getPosition).collect(Collectors.joining(";"));
        String primaryOrg = assignments.stream().filter(item -> Boolean.TRUE.equals(item.getIsPrimary()))
                .map(item -> item.getOrg().getName()).findFirst().orElse("");
        String gender = entity.getGender() == null ? "" : entity.getGender().name();
        return switch (layout) {
            // XLSX 按 String 写入文本单元格。回导匹配依赖原值，不能额外添加单引号。
            case IMPORT_TEMPLATE -> java.util.Arrays.asList(entity.getUsername(), entity.getName(),
                    entity.getNumber(), entity.getEmail(), entity.getPhone(), gender,
                    entity.getBirthday() == null ? "" : entity.getBirthday().toString(),
                    assignments.stream().map(UserAssignmentExcel::format).collect(Collectors.joining(";")),
                    assignments.stream().map(item -> Boolean.TRUE.equals(item.getIsOrgLeader()) ? "是" : "否")
                            .collect(Collectors.joining(";")));
            case EXPORT_TEMPLATE -> java.util.Arrays.asList(safe(entity.getUsername()), safe(entity.getName()),
                    safe(entity.getNumber()), safe(entity.getEmail()), safe(entity.getPhone()), gender,
                    entity.getBirthday(), Boolean.TRUE.equals(entity.getEnabled()) ? "可用" : "禁用", safe(orgNames),
                    safe(positions), safe(primaryOrg), entity.getCreateTime());
        };
    }

    private String exportFileName(DataExportLayout layout) {
        return switch (layout) {
            case EXPORT_TEMPLATE -> "用户-完整信息.xlsx";
            case IMPORT_TEMPLATE -> "用户-导入模板.xlsx";
        };
    }

    private String safe(String value) {
        return excelWorkbookService.safeText(value == null ? "" : value);
    }
}
