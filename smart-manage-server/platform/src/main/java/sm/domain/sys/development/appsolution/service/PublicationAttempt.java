package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import cn.dev33.satoken.exception.SaTokenException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.CannotAcquireLockException;

import sm.domain.sys.development.common.PublicationLimits;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 每次执行请求独享。只传递已经复核的脱敏计划与当前阶段，失败回执在原事务回滚后另行保存。 */
@Slf4j
final class PublicationAttempt<Step> {
    private List<Step> steps = List.of();
    private String phase;

    /** 两次调用分别经过事务代理。若失败登记也无法取得请求锁，原请求仍可能成功，不能另起请求重复写入。 */
    <Receipt> Receipt execute(String requestId, Supplier<Receipt> write, Function<String, Receipt> failure) {
        String reason;
        try {
            return write.get();
        } catch (BizException rejected) {
            reason = rejected.getMsg();
        } catch (SaTokenException denied) {
            // 参与方的鉴权失败仍由统一异常处理返回。
            throw denied;
        } catch (CannotAcquireLockException busy) {
            reason = PublicationLimits.LOCK_MESSAGE;
        } catch (RuntimeException exception) {
            log.error("应用发布事务异常，请求 {}，异常类型 {}", requestId, exception.getClass().getName());
            reason = "请核对数据库状态与应用日志后重新预检";
        }
        try {
            return failure.apply(reason);
        } catch (CannotAcquireLockException busy) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "暂时无法确认执行结果，请稍后按原请求号重试", busy);
        }
    }

    void verified(List<Step> steps) {
        this.steps = List.copyOf(steps);
    }

    List<Step> steps() {
        return steps;
    }

    void writing(String phase) {
        this.phase = phase;
    }

    String failed() {
        return phase == null ? "执行前核对失败，未写入业务变更" : phase + "失败，本批变更已回滚";
    }
}
