package sm.domain.sys.monitor.operatelog.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import cn.dev33.satoken.stp.StpUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.monitor.common.model.form.AuditLogDetailForm;
import sm.domain.sys.monitor.operatelog.constant.OperateLogPermission;
import sm.domain.sys.monitor.operatelog.model.form.OperateLogListForm;
import sm.domain.sys.monitor.operatelog.model.vo.OperateLogDetailVO;
import sm.domain.sys.monitor.operatelog.model.vo.OperateLogListVO;
import sm.domain.sys.monitor.operatelog.service.OperateLogService;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.security.authorization.PersonalSessionAllowed;

@RestController
@Tag(name = "系统服务-操作日志", description = "操作日志查询")
@RequiredArgsConstructor
public class OperateLogController {
    private final OperateLogService service;

    @PostMapping("/sys/log/operate/listPage")
    @Operation(summary = "操作日志分页")
    @SaCheckPermission(OperateLogPermission.LIST)
    public Result<PageData<OperateLogListVO>> listPage(@Valid @RequestBody OperateLogListForm form) {
        return Result.success(service.listPage(form));
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/log/operate/current/listPage")
    @Operation(summary = "当前账号操作日志分页", description = "仅返回当前用户的概要信息")
    public Result<PageData<OperateLogListVO>> currentListPage(@Valid @RequestBody OperateLogListForm form) {
        return Result.success(service.listCurrentPage(form, StpUtil.getLoginIdAsLong()));
    }

    @PostMapping("/sys/log/operate/detail")
    @Operation(summary = "操作日志详情")
    @SaCheckPermission(OperateLogPermission.DETAIL)
    public Result<OperateLogDetailVO> detail(@Valid @RequestBody AuditLogDetailForm form) {
        return Result.success(service.detail(form.id(), form.createTime()));
    }
}
