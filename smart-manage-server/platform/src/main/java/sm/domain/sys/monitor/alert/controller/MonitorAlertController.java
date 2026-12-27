package sm.domain.sys.monitor.alert.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.monitor.alert.constant.MonitorAlertPermission;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertIncidentListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertNotificationListForm;
import sm.domain.sys.monitor.alert.model.form.MonitorAlertRuleSaveForm;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertIncidentVO;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertNotificationVO;
import sm.domain.sys.monitor.alert.model.vo.MonitorAlertRuleVO;
import sm.domain.sys.monitor.alert.service.MonitorAlertService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequestMapping("/sys/monitor/alert")
@RequiredArgsConstructor
public class MonitorAlertController {
    private final MonitorAlertService service;

    @GetMapping("/rules")
    @SaCheckPermission(MonitorAlertPermission.VIEW)
    public Result<List<MonitorAlertRuleVO>> rules() {
        return Result.success(service.rules());
    }

    @PutMapping("/rules")
    @SaCheckPermission(MonitorAlertPermission.MANAGE)
    public Result<Void> saveRule(@Valid @RequestBody MonitorAlertRuleSaveForm form) {
        service.saveRule(form);
        return Result.success();
    }

    @GetMapping("/notifications")
    @SaCheckPermission(MonitorAlertPermission.VIEW)
    public Result<PageData<MonitorAlertNotificationVO>> notifications(@Valid MonitorAlertNotificationListForm form) {
        return Result.success(service.notifications(form));
    }

    @GetMapping("/incidents")
    @SaCheckPermission(MonitorAlertPermission.VIEW)
    public Result<PageData<MonitorAlertIncidentVO>> incidents(
            @Valid MonitorAlertIncidentListForm form) {
        return Result.success(service.incidents(form));
    }
}
