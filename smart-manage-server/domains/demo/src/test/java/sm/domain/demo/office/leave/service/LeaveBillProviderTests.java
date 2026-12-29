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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.mapper.LeaveReferenceSql;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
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
        assertThrows(IllegalStateException.class, () -> provider.read(1L));
        assertThrows(IllegalStateException.class, () -> provider.createDraft(draft));
        try (var transaction = mockStatic(TransactionSynchronizationManager.class); var login = mockStatic(StpUtil.class)) {
            transaction.when(TransactionSynchronizationManager::isActualTransactionActive).thenReturn(true);
            transaction.when(TransactionSynchronizationManager::isCurrentTransactionReadOnly).thenReturn(true);
            assertThrows(IllegalStateException.class, () -> provider.read(1L));
            assertThrows(IllegalStateException.class, () -> provider.createDraft(draft));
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
            login.verify(() -> StpUtil.checkPermission(LeavePermission.LIST), org.mockito.Mockito.times(2));
            login.when(() -> StpUtil.checkPermission(LeavePermission.LIST)).thenThrow(NotPermissionException.class);
            assertThrows(NotPermissionException.class, () -> provider.query(QUERY));
        }
        verifyNoInteractions(mapper, users, numbers);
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
            });
            var denied = assertThrows(BizException.class, () -> provider.createDraft(draft(FIELDS)));
            assertThat(denied.getCode()).isEqualTo(ResultEnum.PERMISSION_ERROR.getCode());
            when(user.getOrgId()).thenReturn(12L);
            var switched = assertThrows(BizException.class, () -> provider.createDraft(draft(FIELDS)));
            assertThat(switched.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
        }
        verifyNoInteractions(mapper, users, numbers);
    }

    private static BillDraft draft(Map<String, Object> fields) {
        return new BillDraft(11L, LocalDate.of(2026, 1, 1), fields, Map.of());
    }
}
