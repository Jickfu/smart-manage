package sm.domain.sys.base.user.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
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
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.entity.UserImportReceiptEntity;
import sm.domain.sys.base.user.model.enums.UserImportMode;
import sm.domain.sys.base.user.model.enums.UserImportTransactionMode;
import sm.domain.sys.base.user.model.form.CurrentUserProfileForm;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;
import sm.system.excel.ExcelDataRow;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;
import sm.system.storage.FileStoragePurpose;
import sm.system.storage.FileStoreResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserImportServiceTests {
    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();

    @AfterAll
    static void closeValidators() {
        VALIDATORS.close();
    }

    @BeforeAll
    static void initializeEntityMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "user-import"), UserEntity.class);
    }

    @ParameterizedTest
    @EnumSource(UserImportTransactionMode.class)
    void invalidAccountsAndHistoricalOrganizationsAreRejectedBeforeBatching(UserImportTransactionMode mode) {
        var disabled = row("user-2", "用户2", "N002");
        var archived = row("user-3", "用户3", "N003");
        var leader = row("user-4", "用户4", "N004");
        var headers = UserExcelSchema.IMPORT_HEADERS;
        disabled.put(headers.get(7), "OFF:专员");
        archived.put(headers.get(7), "OLD:经理");
        leader.put(headers.get(7), "OK:经理");
        leader.put(headers.get(8), "是");
        var obsolete = row("user-5", "用户5", "N005");
        obsolete.put(headers.get(7), "OBSOLETE:经理");
        Fixture fixture = fixture(excelRows(row("administrator", "管理员", "N001"), disabled, archived, leader, obsolete));
        when(fixture.orgReferenceReader().findAll()).thenReturn(List.of(
                new OrgReference(11L, null, "OFF", "停用", "OFF", "停用", "DEPARTMENT", false, false),
                new OrgReference(12L, null, "OLD", "封存", "OLD", "封存", "DEPARTMENT", false, true),
                new OrgReference(13L, null, "OK", "正常", "OK", "正常", "DEPARTMENT", true, false)));
        when(fixture.userMapper().selectList(any())).thenReturn(List.of(
                existing(1L, "administrator", "N001"), existing(2L, "user-2", "N002"),
                existing(3L, "user-3", "N003"), existing(4L, "user-4", "N004"), existing(5L, "user-5", "N005")));
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any()))
                .thenReturn(new UserImportTxService.BatchCommitResult(List.of(4L), null));

        var result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.UPDATE_ONLY, mode);

        assertThat(result.errors()).hasSize(4)
                .anyMatch(error -> error.contains("第 2 行") && error.contains("管理员账号"))
                .anyMatch(error -> error.contains("第 3 行") && error.contains("已停用或已封存"))
                .anyMatch(error -> error.contains("第 4 行") && error.contains("已停用或已封存"))
                .anyMatch(error -> error.contains("第 6 行") && error.contains("任职组织编码不存在或已变更"));
        if (mode == UserImportTransactionMode.ATOMIC) {
            assertThat(result.success()).isZero();
            verify(fixture.importTxService(), never()).commitBatch(any(), any(), any(), any(), any());
        } else {
            assertThat(result.success()).isOne();
            verify(fixture.importTxService()).commitBatch(argThat(forms -> forms.size() == 1
                    && forms.getFirst().getId().equals(4L)
                    && forms.getFirst().getAssignments().getFirst().getIsOrgLeader()), isNull(), any(), any(), any());
        }
    }

    @Test
    void overlongFieldsAreRejectedByRowBeforeWritingTheValidBatch() {
        var headers = UserExcelSchema.IMPORT_HEADERS;
        var position = row("user-3", "用户3", "N003");
        position.put(headers.get(7), "OK:" + "职".repeat(201));
        var email = row("user-4", "用户4", "N004");
        email.put(headers.get(3), "a".repeat(60) + "@" + "b.".repeat(96) + "org");
        var accepted = row("user-5", "名".repeat(255), "N".repeat(100));
        accepted.put(headers.get(7), "OK:" + "职".repeat(200));
        accepted.put(headers.get(3), "a".repeat(59) + "@" + "b.".repeat(96) + "org");
        var fixture = fixture(excelRows(row("user-1", "名".repeat(256), "N001"),
                row("user-2", "用户2", "N".repeat(101)), position, email, accepted));
        when(fixture.orgReferenceReader().findAll()).thenReturn(List.of(
                new OrgReference(13L, null, "OK", "正常", "OK", "正常", "DEPARTMENT", true, false)));
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any()))
                .thenReturn(new UserImportTxService.BatchCommitResult(List.of(5L), null));

        var result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.CREATE_ONLY, UserImportTransactionMode.BATCH);

        assertThat(result.errors()).containsExactly("第 2 行：姓名不能超过255个字符", "第 3 行：工号不能超过100个字符",
                "第 4 行：职位不能超过200个字符", "第 5 行：邮箱不能超过255个字符");
        assertThat(result.success()).isOne();
        verify(fixture.importTxService()).commitBatch(argThat(forms -> forms.size() == 1
                && forms.getFirst().getUsername().equals("user-5")), any(), any(), any(), argThat(organizations -> organizations.containsKey("OK")));
    }

    @Test
    void profileNameSharesTheSameLengthLimit() {
        var profile = new CurrentUserProfileForm();
        profile.setName("名".repeat(255));
        assertThat(VALIDATORS.getValidator().validate(profile)).isEmpty();
        profile.setName("名".repeat(256));
        assertThat(VALIDATORS.getValidator().validate(profile)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void batchFailureReportsOriginalNonContiguousExcelRows(boolean organizationChanged) {
        Fixture fixture = fixture(excelRows(
                row("user-1", "用户1", "N001"),
                row("", "非法行", "N002"),
                row("user-3", "用户3", "N003"),
                row("user-4", "用户4", "N004")));
        when(fixture.userMapper().selectList(any())).thenReturn(List.of(
                existing(1L, "user-1", "N001"), existing(3L, "user-3", "N003"),
                existing(4L, "user-4", "N004")));
        RuntimeException failure = organizationChanged ? new UserWriter.OrganizationChanged() : new IllegalStateException("database offline");
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any())).thenThrow(failure);

        UserImportResultVO result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.UPDATE_ONLY,
                UserImportTransactionMode.BATCH);

        String reason = organizationChanged ? "任职组织编码或状态已变化，请核对后重新导入" : "写入失败";
        assertThat(result.errors()).anyMatch(error -> error.contains("第2、4至5行" + reason));
        assertThat(result.errors()).noneMatch(error -> error.contains("database offline"));
        assertThat(result.success()).isZero();
    }

    @Test
    void conflictCheckIgnoresSelfAndReportsNormalizedKeysOnOriginalRows() {
        var own = row("self", "本人", "N001");
        own.put(UserExcelSchema.IMPORT_HEADERS.get(3), "Self@example.org");
        var email = row("second", "用户二", "N002");
        email.put(UserExcelSchema.IMPORT_HEADERS.get(3), "taken@example.org");
        var phone = row("third", "用户三", "N003");
        phone.put(UserExcelSchema.IMPORT_HEADERS.get(4), "13800000001");
        var fixture = fixture(excelRows(own, email, phone, row("fourth", "用户四", "N004")));
        var self = existing(1L, "self", "N001");
        self.setEmail("self@example.org");
        var other = existing(5L, "other", "N004");
        other.setEmail(" TAKEN@EXAMPLE.ORG ");
        other.setPhone(" 13800000001 ");
        when(fixture.userMapper().selectList(any())).thenReturn(List.of(self));
        when(fixture.userMapper().selectImportConflicts(Set.of("N001", "N002", "N003", "N004"),
                Set.of("self@example.org", "taken@example.org"), Set.of("13800000001"))).thenReturn(List.of(self, other));

        var result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.UPSERT, UserImportTransactionMode.ATOMIC);

        assertThat(result.errors()).containsExactly("第 3 行：邮箱已存在", "第 4 行：手机号已存在", "第 5 行：工号已存在");
        verify(fixture.importTxService(), never()).commitBatch(any(), any(), any(), any(), any());
    }

    @Test
    void atomicPrevalidationRejectsDuplicateBusinessNumbersBeforeWrite() {
        Fixture fixture = fixture(excelRows(
                row("user-1", "用户1", "N001"),
                row("user-2", "用户2", "N001")));

        UserImportResultVO result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.CREATE_ONLY,
                UserImportTransactionMode.ATOMIC);

        assertThat(result.errors()).anyMatch(error -> error.contains("工号与第 2 行重复"));
        verify(fixture.importTxService(), never()).commitBatch(any(), any(), any(), any(), any());
    }

    @Test
    void batchReturnsOneCredentialArtifactForSuccessfulTransactionUnit() {
        Fixture fixture = fixture(excelRows(row("user-1", "用户1", "N001")));
        PreparedFileArtifact prepared = mock(PreparedFileArtifact.class);
        when(fixture.fileArtifactService().prepare(any(), any(), any(), any(), any(), any())).thenReturn(prepared);
        FileArtifactReference reference = new FileArtifactReference(10L, "用户初始密码-第2行.xlsx",
                LocalDateTime.now().plusHours(1));
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any())).thenReturn(
                new UserImportTxService.BatchCommitResult(List.of(1L), reference));

        UserImportResultVO result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.CREATE_ONLY,
                UserImportTransactionMode.BATCH);

        assertThat(result.credentialFiles()).containsExactly(reference);
        assertThat(result.success()).isEqualTo(1);
    }

    @Test
    void unresolvedCommitStopsBeforeNextBatchAndKeepsReceiptAndPreparedCredentials() {
        var rows = java.util.stream.IntStream.rangeClosed(2, 202)
                .mapToObj(index -> new ExcelDataRow(index, row("user-" + index, "用户" + index, "N" + index)))
                .toList();
        var fixture = fixture(rows);
        var requestId = UUID.randomUUID();
        var prepared = mock(PreparedFileArtifact.class);
        var stored = mock(FileStoreResult.class);
        when(stored.getStoredPath()).thenReturn("file-key");
        when(prepared.stored()).thenReturn(stored);
        when(fixture.fileArtifactService().prepare(any(), any(), any(), any(), any(), any())).thenReturn(prepared);
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("connection lost"));
        when(fixture.importTxService().inspectCommit(requestId.toString()))
                .thenThrow(new IllegalStateException("database offline"));

        var result = fixture.service().importUsers(requestId, file(), UserImportMode.CREATE_ONLY, UserImportTransactionMode.BATCH);

        assertThat(result.pending()).isTrue();
        assertThat(result.failed()).isZero();
        assertThat(result.credentialFiles()).isEmpty();
        assertThat(result.errors()).isEmpty();
        verify(fixture.importTxService()).commitBatch(any(), any(), any(), any(), any());
        verify(fixture.importTxService()).inspectCommit(requestId.toString());
        verify(fixture.importTxService(), never()).finish(any(), any());
        verify(fixture.fileArtifactService(), never()).discardQuietly(any(), any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void discardPreparedCredentialsOnlyAfterConfirmedRollback(boolean committed) {
        var fixture = fixture(excelRows(row("user-1", "用户1", "N001")));
        var prepared = mock(PreparedFileArtifact.class);
        var credential = new FileArtifactReference(11L, "初始密码.xlsx", LocalDateTime.now().plusHours(1));
        when(fixture.fileArtifactService().prepare(any(), any(), any(), any(), any(), any())).thenReturn(prepared);
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("connection lost"));
        if (committed) {
            when(fixture.importTxService().inspectCommit(any())).thenReturn(new UserImportResultVO(true, List.of("第2行"),
                    1, 1, 0, List.of(), List.of(), List.of(credential), null));
        }

        var result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.CREATE_ONLY, UserImportTransactionMode.BATCH);

        assertThat(result.pending()).isFalse();
        if (committed) {
            assertThat(result.success()).isOne();
            assertThat(result.credentialFiles()).containsExactly(credential);
            verify(fixture.fileArtifactService(), never()).discardQuietly(any(), any());
        } else {
            assertThat(result.failed()).isOne();
            assertThat(result.credentialFiles()).isEmpty();
            verify(fixture.fileArtifactService()).discardQuietly(eq(prepared), any());
        }
    }

    @Test
    void displayCacheRefreshFailureDoesNotChangeCommittedBatchToFailure() {
        Fixture fixture = fixture(excelRows(row("user-1", "用户1", "N001")));
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any())).thenReturn(
                new UserImportTxService.BatchCommitResult(List.of(1L), null));
        doThrow(new IllegalStateException("redis offline"))
                .when(fixture.userCacheInvalidator()).refreshUsers(List.of(1L));

        UserImportResultVO result = fixture.service().importUsers(UUID.randomUUID(), file(), UserImportMode.CREATE_ONLY,
                UserImportTransactionMode.BATCH);

        assertThat(result.success()).isEqualTo(1);
        assertThat(result.failed()).isZero();
        assertThat(result.warnings()).anyMatch(warning -> warning.contains("用户展示缓存刷新失败"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void mixedBatchAlwaysReturnsCommittedCredentialsEvenWhenReportStorageFails(boolean failReport) {
        var excel = new ExcelWorkbookService();
        var fixture = fixture(excel);
        var content = excel.write("用户", UserExcelSchema.IMPORT_HEADERS, List.of(
                List.of("valid-user", "用户", "N01"),
                List.of("invalid-user", "用户", "N02", "", "", "X".repeat(ExcelWorkbookService.MAX_CELL_LENGTH))));
        var credential = new FileArtifactReference(10L, "初始密码.xlsx", LocalDateTime.now().plusHours(1));
        var report = new FileArtifactReference(11L, "错误报告.xlsx", LocalDateTime.now().plusDays(1));
        when(fixture.fileArtifactService().prepare(any(), any(), any(), any(), any(), any()))
                .thenReturn(mock(PreparedFileArtifact.class));
        when(fixture.importTxService().commitBatch(any(), any(), any(), any(), any()))
                .thenReturn(new UserImportTxService.BatchCommitResult(List.of(1L), credential));
        var creation = when(fixture.fileArtifactService().create(eq(FileStoragePurpose.DATA_IMPORT_ERROR),
                any(), any(), any(), any(), isNull()));
        if (failReport) {
            creation.thenThrow(new IllegalStateException("storage offline"));
        } else {
            creation.thenReturn(report);
        }

        var result = fixture.service().importUsers(UUID.randomUUID(), new MockMultipartFile("file", "users.xlsx", null, content),
                UserImportMode.CREATE_ONLY, UserImportTransactionMode.BATCH);

        assertThat(result.total()).isEqualTo(2);
        assertThat(result.success()).isOne();
        assertThat(result.failed()).isOne();
        assertThat(result.credentialFiles()).containsExactly(credential);
        assertThat(result.errors()).containsExactly("第 3 行：性别只能填写 MALE、FEMALE 或留空");
        if (failReport) {
            assertThat(result.errorFile()).isNull();
            assertThat(result.warnings()).containsExactly("错误报告生成失败，请查看本次导入的错误明细");
        } else {
            assertThat(result.errorFile()).isEqualTo(report);
            assertThat(result.warnings()).isEmpty();
        }
    }

    @Test
    void requiresTheLeaderColumnBeforeWritingUsers() {
        var excel = new ExcelWorkbookService();
        var fixture = fixture(excel);
        var content = excel.write("用户", UserExcelSchema.IMPORT_HEADERS.subList(0, 8),
                List.of(List.of("user-1", "用户", "N01")));

        assertThatThrownBy(() -> fixture.service().importUsers(UUID.randomUUID(), new MockMultipartFile("file", "users.xlsx", null, content),
                UserImportMode.UPSERT, UserImportTransactionMode.ATOMIC))
                .isInstanceOf(BizException.class).hasMessageContaining("表头与当前模板不一致");
        verify(fixture.importTxService(), never()).commitBatch(any(), any(), any(), any(), any());
    }

    @Test
    void replayRequiresTheOriginalOwnerAndFileAndNeverReissuesCredentials() {
        var fixture = fixture(List.of());
        UUID requestId = UUID.randomUUID();
        fixture.service().importUsers(requestId, file(), UserImportMode.CREATE_ONLY, UserImportTransactionMode.ATOMIC);
        var digest = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(fixture.importTxService()).reserve(eq(requestId.toString()), eq(1L), digest.capture(), eq(0), any());
        var receipt = new UserImportReceiptEntity();
        receipt.setRequestDigest(digest.getValue());
        receipt.setOwnerUserId(1L);
        var credential = new FileArtifactReference(18L, "初始密码.xlsx", LocalDateTime.now().plusHours(1));
        var stored = new UserImportResultVO(false, List.of("第2行"), 1, 1, 0,
                List.of(), List.of(), List.of(credential), null);
        receipt.setResultJson(JsonMapper.builder().build().writeValueAsString(stored));
        when(fixture.receipts().find(requestId.toString())).thenReturn(receipt);
        when(fixture.fileArtifactService().availableForCurrentUser(any())).thenReturn(List.of(credential), List.of());

        var replay = fixture.service().importUsers(requestId, file(), UserImportMode.CREATE_ONLY, UserImportTransactionMode.ATOMIC);
        assertThat(replay.credentialFiles()).containsExactly(credential);
        assertThat(fixture.service().result(requestId).credentialFiles()).isEmpty();
        assertThatThrownBy(() -> fixture.service().importUsers(requestId, file(), UserImportMode.UPSERT, UserImportTransactionMode.ATOMIC))
                .isInstanceOf(BizException.class).hasMessageContaining("不一致");
        var differentFile = new MockMultipartFile("file", "users.xlsx", null, new byte[]{2});
        assertThatThrownBy(() -> fixture.service().importUsers(requestId, differentFile, UserImportMode.CREATE_ONLY, UserImportTransactionMode.ATOMIC))
                .isInstanceOf(BizException.class).hasMessageContaining("不一致");
        receipt.setOwnerUserId(2L);
        assertThatThrownBy(() -> fixture.service().result(requestId)).isInstanceOf(BizException.class).hasMessageContaining("尚未找到");
        verify(fixture.importTxService(), never()).commitBatch(any(), any(), any(), any(), any());
    }

    private Fixture fixture(List<ExcelDataRow> rows) {
        ExcelWorkbookService excelWorkbookService = mock(ExcelWorkbookService.class);
        when(excelWorkbookService.read(any(byte[].class), eq(UserExcelSchema.IMPORT_HEADERS))).thenReturn(rows);
        when(excelWorkbookService.write(any(), any(), any())).thenReturn(new byte[]{1});
        return fixture(excelWorkbookService);
    }

    private Fixture fixture(ExcelWorkbookService excelWorkbookService) {
        UserMapper userMapper = mock(UserMapper.class);
        OrgReferenceReader orgReferenceReader = mock(OrgReferenceReader.class);
        UserImportTxService importTxService = mock(UserImportTxService.class);
        FileArtifactService fileArtifactService = mock(FileArtifactService.class);
        UserCacheInvalidator userCacheInvalidator = mock(UserCacheInvalidator.class);
        when(orgReferenceReader.findAll()).thenReturn(List.of());
        var receipts = mock(UserImportReceiptMapper.class);
        var identity = mock(CurrentUserContext.class);
        when(identity.getUserId()).thenReturn(1L);
        when(importTxService.reserve(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), any())).thenReturn(true);
        when(importTxService.inspectCommit(any())).thenReturn(new UserImportResultVO(true, List.of(), 0, 0, 0,
                List.of(), List.of(), List.of(), null));
        UserImportService service = new UserImportService(excelWorkbookService, userMapper, orgReferenceReader,
                importTxService, fileArtifactService, VALIDATORS.getValidator(),
                new sm.domain.sys.base.weakpassword.service.PasswordPolicyService(
                        mock(sm.domain.sys.base.weakpassword.mapper.WeakPasswordMapper.class),
                        sm.domain.sys.base.passwordconfig.service.PasswordPolicyFixtures.defaults()),
                userCacheInvalidator, receipts, identity, JsonMapper.builder().build());
        return new Fixture(service, userMapper, importTxService, fileArtifactService, userCacheInvalidator, orgReferenceReader, receipts);
    }

    @SafeVarargs
    private final List<ExcelDataRow> excelRows(Map<String, String>... rows) {
        return java.util.stream.IntStream.range(0, rows.length)
                .mapToObj(index -> new ExcelDataRow(index + 2, rows[index]))
                .toList();
    }

    private Map<String, String> row(String username, String name, String number) {
        Map<String, String> row = new LinkedHashMap<>();
        for (String header : UserExcelSchema.IMPORT_HEADERS) {
            row.put(header, "");
        }
        row.put(UserExcelSchema.IMPORT_HEADERS.get(0), username);
        row.put(UserExcelSchema.IMPORT_HEADERS.get(1), name);
        row.put(UserExcelSchema.IMPORT_HEADERS.get(2), number);
        return row;
    }

    private UserEntity existing(Long id, String username, String number) {
        UserEntity entity = new UserEntity();
        entity.setId(id);
        entity.setUsername(username);
        entity.setName(username);
        entity.setNumber(number);
        entity.setVersion(0);
        return entity;
    }

    private MockMultipartFile file() {
        return new MockMultipartFile("file", "users.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", new byte[]{1});
    }

    private record Fixture(UserImportService service, UserMapper userMapper, UserImportTxService importTxService,
            FileArtifactService fileArtifactService,
            UserCacheInvalidator userCacheInvalidator, OrgReferenceReader orgReferenceReader, UserImportReceiptMapper receipts) {
    }
}
