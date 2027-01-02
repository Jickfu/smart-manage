package sm.domain.sys.development.billdesign.service;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper.Notice;
import sm.domain.sys.development.billdesign.model.form.BillActionBatchForm;
import sm.domain.sys.development.billdesign.model.vo.BillActionResultVO;
import sm.domain.sys.message.inbox.contract.InboxNotificationCommand;
import sm.domain.sys.message.inbox.contract.InboxNotificationPublisher;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BillExecutionTests {
    @Test
    void rollbackReceiptKeepsTheTimeOfEachIndividualCommand() {
        var json = JsonMapper.builder().build();
        var execution = new BillExecution();
        TransactionSynchronizationManager.initSynchronization();
        try {
            execution.begin(new BillOperationLog.Host("sys.base.order", 1, 2L, 3L, "fill", "fillRemaining.v1", true));
            execution.end();
            var first = execution.entry(json, "执行异常", false);
            var replay = execution.entry(json, "执行异常", false);
            assertThat(replay.elapsedMicros()).isEqualTo(first.elapsedMicros());
            assertThat(replay.notifyUser()).isFalse();
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void separateTransactionsKeepEarlierReceiptsWhenAccessChangesMidBatch() {
        var commands = mock(BillRuntimeTxService.class);
        var service = new BillRuntimeService(commands, mock(BillExecutionTxService.class));
        var first = new BillActionResultVO(11L, "first", true, "执行成功", List.of());
        when(commands.executeActions(any(), eq("EACH"), any())).thenReturn(List.of(first))
                .thenThrow(new BizException(ResultEnum.PERMISSION_ERROR, "详细原因不应返回"));
        var request = new BillActionBatchForm("sys.base.order", 1, 2L, "fill", "EACH",
                List.of(new BillActionBatchForm.Item(11L, 1), new BillActionBatchForm.Item(22L, 2), new BillActionBatchForm.Item(33L, 3)));
        var result = service.executeBatch(request);
        assertThat(result.logSuccessful()).isFalse();
        assertThat(result.records().getFirst()).isEqualTo(first);
        assertThat(result.records().get(1).message()).isEqualTo("操作不可用，请刷新后核对版本和权限");
        assertThat(result.records().getLast().message()).contains("未执行");
        verify(commands, times(2)).executeActions(any(), eq("EACH"), any());
    }

    @Test
    void deliveryRetainsItsIdentityAndExpiryAndIsFencedByClaimNumber() {
        var mapper = mock(BillExecutionMapper.class);
        var inbox = mock(InboxNotificationPublisher.class);
        var factory = new DefaultListableBeanFactory();
        factory.registerSingleton("inbox", inbox);
        var tx = new BillExecutionTxService(mapper, JsonMapper.builder().build());
        var worker = new BillExecutionService(tx, factory.getBeanProvider(InboxNotificationPublisher.class));
        var now = LocalDateTime.of(2030, 2, 3, 4, 5);
        var first = new Notice("run", 9L, "fill", now, 1);
        var retry = new Notice("run", 9L, "fill", now, 2);
        when(mapper.claim()).thenReturn(first).thenReturn(retry).thenReturn(null);
        when(inbox.publish(any())).thenThrow(new IllegalStateException("内部异常正文")).thenReturn(17L);
        worker.dispatch();
        var capture = ArgumentCaptor.forClass(InboxNotificationCommand.class);
        verify(inbox, times(2)).publish(capture.capture());
        var calls = capture.getAllValues();
        assertThat(calls.getLast()).isEqualTo(calls.getFirst());
        assertThat(calls.getFirst().recipientUserIds()).isEqualTo(List.of(9L));
        assertThat(calls.getFirst().idempotencyKey()).isEqualTo("run:operator");
        verify(mapper).finish("run", 1, "PENDING", "投递失败");
        verify(mapper).finish("run", 2, "SENT", null);
        tx.finish(new Notice("failed", 9L, "fill", now, 5), "投递失败");
        verify(mapper).finish("failed", 5, "FAILED", "投递失败");
    }
}
