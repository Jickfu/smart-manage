package sm.domain.demo.office.leave.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.mapper.LeaveReferenceSql;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.system.datascope.DataScope;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class LeaveBillProviderTests {
    private static final ValidatorFactory VALIDATORS = Validation.buildDefaultValidatorFactory();
    private static final BillQuery QUERY = new BillQuery(1, 10, null);
    private static final Map<String, Object> FIELDS = Map.of("leaveType", "ANNUAL", "reason", "年假", "days", "1.00",
            "startTime", "2026-01-02T09:00", "endTime", "2026-01-02T18:00");
    private final LeaveMapper mapper = mock(LeaveMapper.class);
    private final CurrentUserContext user = mock(CurrentUserContext.class);
    private final NumberGenerator numbers = mock(NumberGenerator.class);
    private final UserReferenceReader users = mock(UserReferenceReader.class);
    private final LeaveDataScope scope = new LeaveDataScope((resource, action) -> new DataScope(false, false, Set.of(), 7L));
    private final LeaveWriter writer = new LeaveWriter(mapper, null, scope, user, numbers);
    private final LeaveBillProvider provider = new LeaveBillProvider(mapper, scope, user, users, writer, VALIDATORS.getValidator());

    @AfterAll
    static void close() {
        VALIDATORS.close();
    }

    @Test
    void refusesAutocommitAndReadOnlyWrites() {
        var draft = draft(FIELDS);
        assertThrows(IllegalStateException.class, () -> provider.query(QUERY));
        assertThrows(IllegalStateException.class, () -> provider.lookup(Set.of(1L)));
        assertThrows(IllegalStateException.class, () -> provider.read(1L));
        assertThrows(IllegalStateException.class, () -> provider.createDraft(draft));
        assertThrows(IllegalStateException.class, () -> provider.prepareDraft(draft));
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            transaction.when(TransactionSynchronizationManager::isCurrentTransactionReadOnly).thenReturn(true);
            assertThrows(IllegalStateException.class, () -> provider.read(1L));
            assertThrows(IllegalStateException.class, () -> provider.createDraft(draft));
            assertThrows(IllegalStateException.class, () -> provider.prepareDraft(draft));
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    @Test
    void checksNativePermissionsBeforeReadingOrWriting() {
        var draft = draft(FIELDS);
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            login.when(() -> StpUtil.checkPermission(LeavePermission.SAVE)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.createDraft(draft));
            login.verify(() -> StpUtil.checkPermission(LeavePermission.DETAIL));
            login.verify(() -> StpUtil.checkPermission(LeavePermission.LIST));
            login.when(() -> StpUtil.checkPermission(LeavePermission.DETAIL)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.read(1L));
            login.verify(() -> StpUtil.checkPermission(LeavePermission.LIST), times(2));
            assertThrows(NotPermissionException.class, () -> provider.lookup(Set.of(1L)));
            login.when(() -> StpUtil.checkPermission(LeavePermission.LIST)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.query(QUERY));
            assertThrows(NotPermissionException.class, () -> provider.lookup(Set.of(1L)));
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "true,false", "false,true"})
    void lookupOnlyAllowsEditingOwnSavedApplicationsInSaveScope(boolean permission, boolean inScope) {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "leave-lookup"), LeaveEntity.class);
        var resolver = mock(DataScopeResolver.class);
        String resource = LeaveResourceRegistration.RESOURCE_TYPE;
        when(resolver.resolve(resource, "VIEW")).thenReturn(new DataScope(false, false, Set.of(11L), 7L));
        when(resolver.resolve(resource, "SAVE")).thenReturn(new DataScope(false, inScope, Set.of(), 7L));
        var target = new LeaveBillProvider(mapper, new LeaveDataScope(resolver), user, users, writer, VALIDATORS.getValidator());
        when(user.getOrgId()).thenReturn(11L);
        when(user.getUserId()).thenReturn(7L);
        when(mapper.selectList(any())).thenReturn(List.of(application(1L, 7L, "A"), application(2L, 8L, "A"), application(3L, 7L, "B")));
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            login.when(() -> StpUtil.hasPermission(LeavePermission.SAVE)).thenReturn(permission);
            var result = target.lookup(Set.of(1L, 2L, 3L, 4L));
            assertThat(result).containsOnlyKeys(1L, 2L, 3L)
                    .containsEntry(1L, new BillLookup.Item("LV1", permission && inScope, "A"))
                    .containsEntry(2L, new BillLookup.Item("LV2", false, "A"))
                    .containsEntry(3L, new BillLookup.Item("LV3", false, "B", true));
        }
        ArgumentCaptor<LambdaQueryWrapper<LeaveEntity>> query = ArgumentCaptor.captor();
        verify(mapper).selectList(query.capture());
        assertThat(query.getValue().getSqlSegment()).contains("org_id =", "org_id IN", "id IN");
        assertThat(query.getValue().getParamNameValuePairs().values()).contains(1L, 2L, 3L, 4L, 11L);
        verify(resolver).resolve(resource, "VIEW");
        verify(resolver, permission ? times(1) : never()).resolve(resource, "SAVE");
        verifyNoInteractions(users, numbers);
    }

    private static LeaveEntity application(long id, long applicant, String status) {
        var entity = new LeaveEntity();
        entity.setId(id);
        entity.setNumber("LV" + id);
        entity.setApplicantId(applicant);
        entity.setBillStatus(status);
        return entity;
    }

    @Test
    void referencesRequireDocumentAccessAndNeverAcceptInternalColumnNames() {
        var ref = new BillObjectRef("demo.office.leave", 2, null, List.of());
        var request = new BillReferenceQuery(1, 20, null, null, null, null, null);
        assertThrows(IllegalStateException.class, () -> provider.references(ref, request));
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            var forged = new BillReferenceQuery(1, 20, null, null, "client_key", "EQ", "私有字段");
            assertThrows(BizException.class, () -> LeaveReferenceSql.select(ref, forged));
            login.when(() -> StpUtil.checkPermission(LeavePermission.DETAIL)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.references(ref, request));
            login.when(() -> StpUtil.checkPermission(LeavePermission.LIST)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.references(ref, request));
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    @Test
    void preparesTheNativeSaveCandidateWithoutWritingOrAllocatingANumber() {
        var allowed = new LeaveDataScope((resource, action) -> new DataScope(false, "SAVE".equals(action), Set.of(), 7L));
        var nativeWriter = new LeaveWriter(mapper, null, allowed, user, numbers);
        var target = new LeaveBillProvider(mapper, allowed, user, users, nativeWriter, VALIDATORS.getValidator());
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            when(user.getOrgId()).thenReturn(11L);
            when(user.getUserId()).thenReturn(7L);
            when(users.findByIds(List.of(7L))).thenReturn(Map.of(7L, new UserReference(7L, "U7", "申请人", null, null, true)));
            var fields = new HashMap<>(FIELDS);
            fields.put("reason", "  年假  ");
            var candidate = target.prepareDraft(draft(fields));
            assertThat(candidate.head().values()).containsAllEntriesOf(FIELDS).containsEntry("applicantId", "7").hasSize(6);
            assertThat(candidate.head().references().get("applicantId").getFirst().name()).isEqualTo("申请人");
            assertThat(candidate.entries()).isEmpty();
            assertThat(candidate.skipped()).isEmpty();
            login.verify(() -> StpUtil.checkPermission(LeavePermission.LIST));
            login.verify(() -> StpUtil.checkPermission(LeavePermission.DETAIL));
            login.verify(() -> StpUtil.checkPermission(LeavePermission.SAVE));
            login.when(() -> StpUtil.checkPermission(LeavePermission.SAVE)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> target.prepareDraft(draft(fields)));
        }
        verifyNoInteractions(mapper, numbers);
    }

    @Test
    void conversionChoiceRequiresBothSaveAndReadbackScopeInTheCurrentOrganization() {
        when(user.getOrgId()).thenReturn(11L);
        when(user.getUserId()).thenReturn(7L);
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            for (var denied : List.of("SAVE", "VIEW")) {
                var restricted = new LeaveDataScope((resource, action) -> new DataScope(false, false, Set.of(denied.equals(action) ? 12L : 11L), 7L));
                var target = new LeaveBillProvider(mapper, restricted, user, users, writer, VALIDATORS.getValidator());
                var failure = assertThrows(BizException.class, () -> target.requireAccess(BillDescriptor.Operation.CREATE_DRAFT));
                assertThat(failure.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
            }
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    @Test
    void validatesNativeFieldsAndSaveScopeBeforeReservingANumber() {
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            when(user.getOrgId()).thenReturn(11L);
            when(user.getUserId()).thenReturn(7L);
            var invalid = Map.of("applicantId", "8", "leaveType", "UNKNOWN", "days", "1.234", "reason", " ",
                    "startTime", "错误时间", "endTime", "2026-01-01T01:00");
            invalid.forEach((field, value) -> {
                var fields = new HashMap<>(FIELDS);
                fields.put(field, value);
                var failure = assertThrows(BizException.class, () -> provider.createDraft(draft(fields)));
                assertThat(failure.getCode()).as(field).isEqualTo(ResultEnum.PARAM_ERROR.getCode());
                assertThat(assertThrows(BizException.class, () -> provider.prepareDraft(draft(fields))).getCode()).as(field).isEqualTo(failure.getCode());
            });
            var denied = assertThrows(BizException.class, () -> provider.createDraft(draft(FIELDS)));
            assertThat(denied.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
            assertThat(assertThrows(BizException.class, () -> provider.prepareDraft(draft(FIELDS))).getCode()).isEqualTo(denied.getCode());
            when(user.getOrgId()).thenReturn(12L);
            var switched = assertThrows(BizException.class, () -> provider.createDraft(draft(FIELDS)));
            assertThat(switched.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
            assertThat(assertThrows(BizException.class, () -> provider.prepareDraft(draft(FIELDS))).getCode()).isEqualTo(switched.getCode());
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    private static BillDraft draft(Map<String, Object> fields) {
        return new BillDraft(11L, LocalDate.of(2026, 1, 1), fields, Map.of());
    }
}
