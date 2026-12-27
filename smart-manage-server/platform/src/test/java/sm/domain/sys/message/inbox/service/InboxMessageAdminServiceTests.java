package sm.domain.sys.message.inbox.service;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.message.inbox.mapper.InboxMessageMapper;
import sm.domain.sys.message.inbox.model.entity.InboxMessageEntity;
import sm.domain.sys.message.inbox.model.form.InboxMessageSaveForm;
import sm.domain.sys.message.inbox.model.form.InboxMessageVersionForm;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.util.TraceIdUtil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InboxMessageAdminServiceTests {
    @Test
    void onlyFullSitePublishCommandsRequireRealAdministrator() throws NoSuchMethodException {
        assertTrue(InboxMessageAdminService.class.getMethod("publish", InboxMessageVersionForm.class)
                .isAnnotationPresent(AdministratorOnly.class));
        assertTrue(InboxMessageAdminService.class.getMethod("retry", InboxMessageVersionForm.class)
                .isAnnotationPresent(AdministratorOnly.class));
        assertFalse(InboxMessageAdminService.class.getMethod("save", InboxMessageSaveForm.class)
                .isAnnotationPresent(AdministratorOnly.class));
    }

    @Test
    void dispatchFailureOnlyPersistsSafeReasonAndTraceId() {
        InboxMessageMapper mapper = mock(InboxMessageMapper.class);
        InboxMessageTxService writes = mock(InboxMessageTxService.class);
        InboxMessageEntity claimed = new InboxMessageEntity();
        claimed.setId(10L);
        claimed.setAttemptCount(2);
        when(mapper.claimPending(any(LocalDateTime.class), eq(1))).thenReturn(List.of(claimed));
        doThrow(new IllegalStateException("内部 SQL 及收件信息")).when(writes).distribute(10L, 2);
        TraceIdUtil.setTraceId("verify-inbox-trace");
        try {
            assertEquals(1, new InboxMessageAdminService(mapper, writes).dispatchPending(1));
        } finally {
            TraceIdUtil.clear();
        }
        var reason = ArgumentCaptor.forClass(String.class);
        verify(writes).markFailed(eq(10L), eq(2), reason.capture());
        assertTrue(reason.getValue().contains("verify-inbox-trace"));
        assertFalse(reason.getValue().contains("内部 SQL 及收件信息"));
    }
}
