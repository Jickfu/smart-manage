package sm.domain.sys.message.inbox.service;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.message.inbox.mapper.InboxRecipientMapper;
import sm.domain.sys.message.inbox.model.form.InboxCursorListForm;
import sm.domain.sys.message.inbox.model.vo.InboxItemVO;
import sm.domain.sys.message.inbox.model.vo.InboxUnreadSummaryVO;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InboxServiceTests {
    @ParameterizedTest
    @CsvSource({"0,0,0,false", "92,7,99,false", "93,7,99,true", "100,7,99,true"})
    void unreadSummaryUsesCurrentUserAndCapsBadgeAtNinetyNine(int announcements, int business, int badge, boolean overflow) {
        InboxRecipientMapper mapper = mock(InboxRecipientMapper.class);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(20L);
        when(mapper.countUnreadByAudience(eq(20L), any(LocalDateTime.class), eq(100)))
                .thenReturn(new InboxRecipientMapper.UnreadCounts(announcements, business));
        SysParamService parameters = mock(SysParamService.class);
        when(parameters.getInt("INBOX_POLL_INTERVAL_SECONDS")).thenReturn(60);
        InboxService service = new InboxService(mapper, mock(InboxMessageTxService.class), context, parameters);

        InboxUnreadSummaryVO result = service.unreadSummary();

        assertEquals(badge, result.unreadCount());
        assertEquals(overflow, result.overflow());
        assertEquals(60, result.pollingIntervalSeconds());
        assertEquals(announcements, result.announcementUnreadCount());
        assertEquals(business, result.businessUnreadCount());
        verify(mapper).countUnreadByAudience(eq(20L), any(LocalDateTime.class), eq(100));
    }

    @Test
    void monthFilterBoundsQueryAndPreservesMicrosecondCursor() {
        InboxRecipientMapper mapper = mock(InboxRecipientMapper.class);
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(20L);
        InboxCursorListForm form = new InboxCursorListForm();
        form.setMonthOnly(true);
        form.setPageSize(1);
        InboxItemVO item = new InboxItemVO();
        item.setMessageId(30L);
        item.setReceivedTime("2026-09-01 12:00:00.123456");
        when(mapper.selectCursorPage(eq(20L), any(), eq(form), eq(2), any(sm.system.query.ListSqlQuery.class))).thenReturn(List.of(item, new InboxItemVO()));
        var page = new InboxService(mapper, mock(InboxMessageTxService.class), context, mock(SysParamService.class)).list(form);
        ArgumentCaptor<LocalDateTime> boundary = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).selectCursorPage(eq(20L), boundary.capture(), eq(form), eq(2), any(sm.system.query.ListSqlQuery.class));
        assertEquals(LocalDateTime.now().withDayOfMonth(1).toLocalDate().atStartOfDay(), boundary.getValue());
        assertTrue(page.hasMore());
        assertEquals(item.getReceivedTime(), page.nextCursorTime());
    }

    @Test
    void zeroDisablesPollingAndUnsafeIntervalsFailClosed() {
        SysParamService parameters = mock(SysParamService.class);
        InboxRecipientMapper mapper = mock(InboxRecipientMapper.class);
        when(mapper.countUnreadByAudience(any(), any(), eq(100))).thenReturn(new InboxRecipientMapper.UnreadCounts(0, 0));
        InboxService service = new InboxService(mapper, mock(InboxMessageTxService.class), mock(CurrentUserContext.class), parameters);
        when(parameters.getInt("INBOX_POLL_INTERVAL_SECONDS")).thenReturn(0);
        assertEquals(0, service.unreadSummary().pollingIntervalSeconds());
        for (Integer interval : new Integer[]{null, -1, 1, 9, 2147484}) {
            when(parameters.getInt("INBOX_POLL_INTERVAL_SECONDS")).thenReturn(interval);
            assertThrows(BizException.class, service::unreadSummary);
        }
    }
}
