package sm.domain.sys.monitor.thread.service;

import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.monitor.common.service.MonitorInstanceRegistry;
import sm.domain.sys.monitor.common.service.MonitorRoutingGateway;
import sm.domain.sys.monitor.thread.model.form.ThreadCollectForm;
import sm.domain.sys.monitor.thread.model.vo.ThreadDiagnosticVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

/** 多实例线程诊断的唯一公开业务入口。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class ThreadDiagnosticService {
    private final MonitorInstanceRegistry instanceRegistry;
    private final MonitorRoutingGateway routingGateway;
    private final ThreadDiagnosticAccessor accessor;

    public ThreadDiagnosticVO list(String instanceId, UUID startupId) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(instanceId);
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localList(startupId)
                : routingGateway.get(instance, "/sys/monitor/internal/thread/list?startupId=" + startupId, ThreadDiagnosticVO.class);
    }

    public ThreadDiagnosticVO detail(String instanceId, UUID startupId, long threadId, int maxDepth) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(instanceId);
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localDetail(startupId, threadId, maxDepth)
                : routingGateway.get(instance,
                        "/sys/monitor/internal/thread/" + threadId + "?startupId=" + startupId + "&maxDepth=" + maxDepth,
                        ThreadDiagnosticVO.class);
    }

    @BizLog(value = "采集热点线程", recordRequest = false, recordResponse = false)
    public ThreadDiagnosticVO hot(ThreadCollectForm form) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(form.getInstanceId());
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localHot(form)
                : routingGateway.post(instance, "/sys/monitor/internal/thread/hot", form, ThreadDiagnosticVO.class);
    }

    @BizLog(value = "采集全量线程快照", recordRequest = false, recordResponse = false)
    public ThreadDiagnosticVO dump(ThreadCollectForm form) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(form.getInstanceId());
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localDump(form)
                : routingGateway.post(instance, "/sys/monitor/internal/thread/dump", form, ThreadDiagnosticVO.class);
    }

    @BizLog(value = "检测线程死锁", recordRequest = false, recordResponse = false)
    public ThreadDiagnosticVO deadlocks(ThreadCollectForm form) {
        MonitorInstanceRegistry.RegisteredInstance instance = instanceRegistry.require(form.getInstanceId());
        return instanceRegistry.isCurrent(instance.getInstanceId())
                ? localDeadlocks(form)
                : routingGateway.post(instance, "/sys/monitor/internal/thread/deadlocks", form,
                        ThreadDiagnosticVO.class);
    }

    public ThreadDiagnosticVO localList(UUID startupId) {
        instanceRegistry.checkCurrentStartup(startupId);
        return accessor.list();
    }

    public ThreadDiagnosticVO localDetail(UUID startupId, long threadId, int maxDepth) {
        instanceRegistry.checkCurrentStartup(startupId);
        return accessor.detail(threadId, maxDepth);
    }

    public ThreadDiagnosticVO localHot(ThreadCollectForm form) {
        instanceRegistry.checkCurrentStartup(form.getStartupId());
        return accessor.hot(form.getSampleMillis() == null ? 1000 : form.getSampleMillis(),
                form.getLimit() == null ? 10 : form.getLimit(),
                form.getMaxDepth() == null ? 64 : form.getMaxDepth());
    }

    public ThreadDiagnosticVO localDump(ThreadCollectForm form) {
        instanceRegistry.checkCurrentStartup(form.getStartupId());
        return accessor.dump(form.getMaxDepth() == null ? 64 : form.getMaxDepth());
    }

    public ThreadDiagnosticVO localDeadlocks(ThreadCollectForm form) {
        instanceRegistry.checkCurrentStartup(form.getStartupId());
        return accessor.deadlocks(form.getMaxDepth() == null ? 128 : form.getMaxDepth());
    }
}
