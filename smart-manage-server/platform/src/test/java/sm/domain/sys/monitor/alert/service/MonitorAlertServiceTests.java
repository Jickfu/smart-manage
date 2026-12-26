package sm.domain.sys.monitor.alert.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;

import sm.domain.sys.monitor.alert.model.form.MonitorAlertIncidentListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertRuleVO;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class MonitorAlertServiceTests {
    @Test
    @SuppressWarnings("unchecked")
    void incidentCountAndRowsUseTheSameLiteralKeyword() {
        var jdbc = mock(JdbcTemplate.class);
        var form = new MonitorAlertIncidentListForm();
        form.setKeyword(" 设备_10%\\ ");
        form.setPageNum(2);
        form.setPageSize(20);
        new MonitorAlertService(jdbc, null, null, null, null).incidents(form);

        String expected = "%设备\\_10\\%\\\\%";
        verify(jdbc).queryForObject(anyString(), eq(Long.class), eq(expected), eq(expected));
        verify(jdbc).query(anyString(), any(RowMapper.class), eq(expected), eq(expected), eq(20), eq(20));
    }

    @Test
    @SuppressWarnings("unchecked")
    void loadsAllRulesAndOrderedRecipientsInTwoQueries() {
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.query(anyString(), any(RowMapper.class))).thenAnswer(invocation -> {
            RowMapper<MonitorAlertRuleVO> mapper = invocation.getArgument(1);
            var rule = mock(ResultSet.class);
            when(rule.getLong("id")).thenReturn(10L, 20L, 30L);
            return List.of(mapper.mapRow(rule, 0), mapper.mapRow(rule, 1), mapper.mapRow(rule, 2));
        });
        doAnswer(invocation -> {
            RowCallbackHandler handler = invocation.getArgument(1);
            var user = mock(ResultSet.class);
            when(user.getLong("rule_id")).thenReturn(10L, 10L, 30L);
            when(user.getLong("id")).thenReturn(2L, 1L, 1L);
            handler.processRow(user);
            handler.processRow(user);
            handler.processRow(user);
            return null;
        }).when(jdbc).query(any(PreparedStatementCreator.class), any(RowCallbackHandler.class));
        var rules = new MonitorAlertService(jdbc, null, null, null, null).rules();
        assertEquals(List.of(2L, 1L), rules.getFirst().recipientUsers().stream()
                .map(MonitorAlertRuleVO.UserRef::id).toList());
        assertTrue(rules.get(1).recipientUsers().isEmpty());
        assertEquals(1L, rules.getLast().recipientUsers().getFirst().id());
        verify(jdbc).query(anyString(), any(RowMapper.class));
        verify(jdbc).query(any(PreparedStatementCreator.class), any(RowCallbackHandler.class));
        verifyNoMoreInteractions(jdbc);
    }

    @Test
    void saveRulePassesCurrentUserToTransaction() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        MonitorAlertTxService txService = mock(MonitorAlertTxService.class);
        CurrentUserContext currentUserContext = mock(CurrentUserContext.class);
        when(currentUserContext.getUserId()).thenReturn(1L);
        MonitorAlertService service = new MonitorAlertService(
                jdbcTemplate,
                txService,
                mock(MonitorAlertStateTxService.class),
                currentUserContext,
                new MonitorMetricValueFormatter());
        MonitorAlertRuleSaveForm form = new MonitorAlertRuleSaveForm(
                1L,
                0,
                true,
                "WARNING",
                BigDecimal.valueOf(0.9),
                300,
                BigDecimal.valueOf(0.8),
                1800,
                false,
                List.of(),
                null);

        service.saveRule(form);

        verify(txService).saveRule(form, 1L);
    }
}
