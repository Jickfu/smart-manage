package sm.domain.sys.monitor.runtime.controller;

import java.util.List;
import java.util.UUID;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.monitor.common.model.vo.MonitorInstanceVO;
import sm.domain.sys.monitor.runtime.constant.RuntimeMonitorPermission;
import sm.domain.sys.monitor.runtime.model.vo.HostSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.InstanceSnapshotVO;
import sm.domain.sys.monitor.runtime.model.vo.MonitorCurrentTelemetryVO;
import sm.domain.sys.monitor.runtime.model.vo.MonitorHistoryPointVO;
import sm.domain.sys.monitor.runtime.model.vo.MonitorTopologyVO;
import sm.domain.sys.monitor.runtime.service.MonitorHistoryService;
import sm.domain.sys.monitor.runtime.service.MonitorSnapshotService;
import sm.domain.sys.monitor.runtime.service.MonitorTopologyService;
import sm.system.response.Result;

@RestController
@RequestMapping("/sys/monitor/runtime")
@RequiredArgsConstructor
public class RuntimeMonitorController {
    private final MonitorTopologyService topologyService;
    private final MonitorHistoryService historyService;
    private final MonitorSnapshotService snapshotService;

    @GetMapping("/instances")
    @SaCheckPermission(RuntimeMonitorPermission.VIEW)
    public Result<List<MonitorInstanceVO>> instances() {
        return Result.success(topologyService.catalogInstances());
    }

    @GetMapping("/topology")
    @SaCheckPermission(RuntimeMonitorPermission.VIEW)
    public Result<List<MonitorTopologyVO>> topology() {
        return Result.success(topologyService.topology());
    }

    @GetMapping("/host-snapshot")
    @SaCheckPermission(RuntimeMonitorPermission.VIEW)
    public Result<MonitorCurrentTelemetryVO<HostSnapshotVO>> hostSnapshot(
            @RequestParam String hostId) {
        return Result.success(snapshotService.host(hostId));
    }

    @GetMapping("/instance-snapshot")
    @SaCheckPermission(RuntimeMonitorPermission.VIEW)
    public Result<MonitorCurrentTelemetryVO<InstanceSnapshotVO>> instanceSnapshot(
            @RequestParam(required = false) String instanceId, @RequestParam(required = false) UUID startupId) {
        return Result.success(snapshotService.instance(instanceId, startupId));
    }

    @GetMapping("/history")
    @SaCheckPermission(RuntimeMonitorPermission.VIEW)
    public Result<List<MonitorHistoryPointVO>> history(
            @RequestParam String scopeType,
            @RequestParam String scopeId,
            @RequestParam(defaultValue = "1h") String range) {
        return Result.success(historyService.history(scopeType, scopeId, range));
    }

    @PostMapping("/instances/retire")
    @SaCheckPermission(RuntimeMonitorPermission.MANAGE)
    public Result<Void> retire(@RequestParam String instanceId, @RequestParam long catalogVersion) {
        topologyService.retire(instanceId, catalogVersion);
        return Result.success();
    }
}
