package sm.domain.sys.message.email.service;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;

import jakarta.mail.Address;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPTransport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.message.email.mapper.EmailTaskMapper;
import sm.domain.sys.message.email.model.entity.EmailAccountEntity;
import sm.domain.sys.message.email.model.entity.EmailAttemptEntity;
import sm.domain.sys.message.email.model.entity.EmailTaskEntity;
import sm.domain.sys.message.email.model.form.RecordListForm;
import sm.system.exception.BizException;
import sm.system.security.crypto.Sm4Cipher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailDeliveryTests {
    @Test
    void recordListSelectsOnlySummaryColumnsAndKeepsFiltersAndStableSort() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "email-list"), EmailTaskEntity.class);
        var tasks = mock(EmailTaskMapper.class);
        var service = new EmailService(null, null, tasks, null, null, null, JsonMapper.builder().build());
        var form = new RecordListForm();
        form.setKeyword("收件人");
        form.setStatus("SUCCESS");
        form.setAccountId(12L);
        form.setSortField("subject");
        form.setSortOrder("ASC");
        when(tasks.selectPage(any(), any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<EmailTaskEntity> query = invocation.getArgument(1);
            assertThat(query.getSqlSelect().split(",")).containsExactlyInAnyOrder(
                    "id", "source_task_id", "scene_key", "account_id", "account_number", "from_address", "from_name",
                    "to_addresses", "subject", "sensitive_content", "status", "attempt_count", "max_attempts",
                    "next_attempt_time", "completed_time", "error_category", "error_message", "trace_id",
                    "create_user", "create_time", "version");
            assertThat(query.getSqlSegment()).contains("subject LIKE", "to_addresses LIKE", "status =", "account_id =")
                    .containsSubsequence("ORDER BY subject ASC", "id DESC");
            assertThat(query.getParamNameValuePairs().values()).contains("%收件人%", "SUCCESS", 12L);
            var task = new EmailTaskEntity();
            task.setSensitiveContent(true);
            task.setToAddresses("[\"recipient@example.com\"]");
            Page<EmailTaskEntity> page = invocation.getArgument(0);
            return page.setRecords(List.of(task));
        });

        var record = service.recordList(form).getRecords().getFirst();
        assertThat(record).containsEntry("sensitiveContent", true).containsEntry("to", List.of("recipient@example.com"));
    }

    @Test
    void validatesMarkupWithoutTreatingBodyTextOrQueryParametersAsAttributes() {
        assertDoesNotThrow(() -> EmailHtmlPolicy.validate("""
                <p>one = 1, contact=team@example.com</p>
                <a href="https://example.com/?content=12">正常链接</a>
                """));
        for (String body : List.of("<script></script>", "<iframe></iframe>", "<form></form>",
                "<object></object>", "<embed>", "<base href='https://example.com'>",
                "<div ONCLICK='test()'></div>", "<a href='java&#x09;script:void(0)'>链接</a>")) {
            assertThrows(BizException.class, () -> EmailHtmlPolicy.validate(body));
        }
    }

    @Test
    void authenticationAndPermanentRejectionsDoNotRetry() throws Exception {
        var authentication = mock(SMTPTransport.class);
        when(authentication.getLastReturnCode()).thenReturn(454);
        doThrow(new AuthenticationFailedException()).when(authentication).connect(any(), anyInt(), any(), any());
        assertStatus(authentication, 1, "FAILED", "FAILED");
        assertStatus(rejection(550), 1, "FAILED", "FAILED");
    }

    @Test
    void greetingResponseDistinguishesTemporaryAndPermanentRejections() throws Exception {
        assertStatus(rejectedGreeting(421), 1, "RETRY_WAIT", "FAILED");
        assertStatus(rejectedGreeting(421), 3, "FAILED", "FAILED");
        assertStatus(rejectedGreeting(550), 1, "FAILED", "FAILED");
    }

    private Transport rejectedGreeting(int code) throws Exception {
        // 由实际 Angus 解析内存中的 SMTP 问候，再向派发逻辑回放同一个异常和返回码。
        var socket = mock(Socket.class);
        when(socket.getInetAddress()).thenReturn(InetAddress.getLoopbackAddress());
        when(socket.getPort()).thenReturn(25);
        when(socket.getInputStream()).thenReturn(new ByteArrayInputStream(
                (code + " Service unavailable\r\n").getBytes(StandardCharsets.US_ASCII)));
        when(socket.getOutputStream()).thenReturn(OutputStream.nullOutputStream());
        try (var smtp = (SMTPTransport) Session.getInstance(new Properties()).getTransport("smtp")) {
            var rejection = assertThrows(MessagingException.class, () -> smtp.connect(socket));
            assertEquals(code, smtp.getLastReturnCode());
            var transport = mock(SMTPTransport.class);
            when(transport.getLastReturnCode()).thenReturn(smtp.getLastReturnCode());
            doThrow(rejection).when(transport).connect(any(), anyInt(), any(), any());
            return transport;
        }
    }

    @Test
    void onlyConfirmedTemporaryFailuresWaitForRetryAndNeverBeyondLimit() throws Exception {
        assertStatus(rejection(451), 1, "RETRY_WAIT", "FAILED");
        assertStatus(rejection(451), 3, "FAILED", "FAILED");
        var unavailable = mock(Transport.class);
        doThrow(new MessagingException("连接拒绝", new ConnectException())).when(unavailable).connect(any(), anyInt(), any(), any());
        assertStatus(unavailable, 1, "RETRY_WAIT", "FAILED");
    }

    @Test
    void temporaryRecipientFailureDoesNotRetryAlreadyAcceptedAddresses() throws Exception {
        var address = new InternetAddress("retry@example.com");
        var temporary = new SMTPAddressFailedException(address, "RCPT TO", 450, "暂不可用");
        var rejected = mock(Transport.class);
        doThrow(new SendFailedException("临时拒收", temporary, null, new Address[]{address}, null))
                .when(rejected).sendMessage(any(), any());
        assertStatus(rejected, 1, "RETRY_WAIT", "FAILED");
        var partial = mock(Transport.class);
        doThrow(new SendFailedException("部分接收", temporary, new Address[]{new InternetAddress("sent@example.com")},
                new Address[]{address}, null)).when(partial).sendMessage(any(), any());
        assertStatus(partial, 1, "UNKNOWN", "UNKNOWN");
    }

    @Test
    void disconnectedDeliveryIsUnknownButCloseAfterAcknowledgementDoesNotUndoSuccess() throws Exception {
        var disconnected = mock(Transport.class);
        doThrow(new MessagingException("中断", new SocketTimeoutException())).when(disconnected).sendMessage(any(), any());
        assertStatus(disconnected, 1, "UNKNOWN", "UNKNOWN");
        var accepted = mock(Transport.class);
        doThrow(new MessagingException("关闭失败")).when(accepted).close();
        assertStatus(accepted, 1, "SUCCESS", "SUCCESS");
    }

    private Transport rejection(int code) throws MessagingException {
        var transport = mock(Transport.class);
        doThrow(new SMTPSendFailedException("DATA", code, "拒收", null, null, null, null))
                .when(transport).sendMessage(any(), any());
        return transport;
    }

    private void assertStatus(Transport transport, int attemptNo, String taskStatus, String attemptStatus)
            throws Exception {
        var tx = mock(EmailTxService.class);
        var account = new EmailAccountEntity();
        account.setFromAddress("from@example.com");
        account.setHost("example.com");
        account.setPort(25);
        account.setEnabled(true);
        account.setConnectionTimeoutMs(1000);
        account.setReadTimeoutMs(1000);
        account.setFromName("最新发件人");
        var task = new EmailTaskEntity();
        task.setAccountId(10L);
        task.setToAddresses("[\"to@example.com\"]");
        task.setSubject("验证投递");
        task.setHtmlBody("<p>正文</p>");
        task.setMaxAttempts(3);
        task.setAttemptCount(attemptNo);
        var attempt = new EmailAttemptEntity();
        attempt.setAttemptNo(attemptNo);
        when(tx.beginAttempt(any(), any())).thenReturn(new EmailTxService.Delivery(task, attempt, account));
        var service = new EmailService(null, null, null, null, tx, mock(Sm4Cipher.class), JsonMapper.builder().build());
        var session = spy(Session.getInstance(new Properties()));
        doReturn(transport).when(session).getTransport("smtp");
        // 使用真实 MIME 组装与本地 Transport 替身，绝不连接外部 SMTP。
        try (var sessions = mockStatic(Session.class)) {
            sessions.when(() -> Session.getInstance(any(Properties.class))).thenReturn(session);
            assertEquals(1, service.dispatchPending(1));
        }
        verify(tx).finishAttempt(task, attempt);
        assertEquals(taskStatus, task.getStatus());
        assertEquals(attemptStatus, attempt.getStatus());
        assertEquals(attemptNo, task.getAttemptCount());
        if ("SUCCESS".equals(taskStatus)) {
            var message = org.mockito.ArgumentCaptor.forClass(jakarta.mail.Message.class);
            verify(transport).sendMessage(message.capture(), any());
            var sender = (InternetAddress) message.getValue().getFrom()[0];
            assertEquals("from@example.com", sender.getAddress());
            assertEquals("最新发件人", sender.getPersonal());
        }
        if ("RETRY_WAIT".equals(taskStatus)) {
            assertNotNull(task.getNextAttemptTime());
        }
    }
}
