package sm.system.exception;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.SaTokenException;
import lombok.extern.slf4j.Slf4j;

import sm.system.response.Result;
import sm.system.response.ResultEnum;
import sm.system.util.TraceIdUtil;

/**
 * @author Chekfu
 */
@Slf4j
public class SaTokenExceptionResult {

    public static Result<String> getExceptionResult(SaTokenException exception) {
        Result<String> result;
        if (exception instanceof NotLoginException) {
            result = Result.error(ResultEnum.UNAUTHORIZED);
        } else if (exception instanceof NotPermissionException permissionException) {
            result = Result.error(ResultEnum.PERMISSION_ERROR.getCode(), ResultEnum.PERMISSION_ERROR.getMsg() + "：" + permissionException.getPermission());
        } else {
            // 早期过滤器可能尚无 Servlet 上下文，认证异常消息也可能包含原始凭据。
            log.error("认证异常，异常类型={}，traceId={}", exception.getClass().getName(), TraceIdUtil.getTraceId());
            result = Result.error(ResultEnum.SERVER_ERROR);
        }
        return result;
    }
}
