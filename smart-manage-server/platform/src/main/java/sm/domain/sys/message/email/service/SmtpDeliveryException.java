package sm.domain.sys.message.email.service;

import java.net.ConnectException;
import java.net.SocketTimeoutException;

import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.SendFailedException;

import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;

/** 只保留安全的 SMTP 结果分类，不将服务器原始响应或凭据带入投递记录。 */
final class SmtpDeliveryException extends RuntimeException {
    final String category;
    final boolean retryable;
    final boolean unknown;

    private SmtpDeliveryException(String category, String message, boolean retryable, boolean unknown) {
        super(message);
        this.category = category;
        this.retryable = retryable;
        this.unknown = unknown;
    }

    static SmtpDeliveryException classify(Exception failure, boolean sending, int connectionReply) {
        boolean temporary = !sending && connectionReply >= 400 && connectionReply < 500;
        boolean permanent = !sending && connectionReply >= 500 && connectionReply < 600;
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof AuthenticationFailedException) {
                return new SmtpDeliveryException("AUTHENTICATION", "SMTP 认证失败", false, false);
            }
            if (cause instanceof SendFailedException rejected
                    && rejected.getValidSentAddresses() != null && rejected.getValidSentAddresses().length > 0) {
                return unconfirmed();
            }
            int code = switch (cause) {
                case SMTPSendFailedException rejected -> rejected.getReturnCode();
                case SMTPAddressFailedException rejected -> rejected.getReturnCode();
                case SMTPSenderFailedException rejected -> rejected.getReturnCode();
                default -> 0;
            };
            if (code >= 500 && code < 600) {
                permanent = true;
            }
            if (code >= 400 && code < 500
                    || !sending && (cause instanceof ConnectException || cause instanceof SocketTimeoutException)) {
                temporary = true;
            }
        }
        if (permanent) {
            return new SmtpDeliveryException("SMTP_REJECTED", "SMTP 服务器永久拒收", false, false);
        }
        if (temporary) {
            return new SmtpDeliveryException("SMTP_TEMPORARY", "SMTP 服务暂时不可用", true, false);
        }
        // 交付报文后断线或超时不能证明对端没有接收，禁止自动重发。
        return sending ? unconfirmed() : new SmtpDeliveryException("SMTP_ERROR", "SMTP 连接或邮件配置错误", false, false);
    }

    private static SmtpDeliveryException unconfirmed() {
        return new SmtpDeliveryException("SMTP_UNCONFIRMED", "无法确认 SMTP 是否已完整接收邮件", false, true);
    }
}
