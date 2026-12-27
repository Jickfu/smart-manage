package sm.system.aop.log;

/** 专用执行记录通过安全的请求标识关联通用操作日志，不能从正常返回推断执行成功。 */
public interface BizLogOutcome {
    boolean logSuccessful();

    String logReference();
}
