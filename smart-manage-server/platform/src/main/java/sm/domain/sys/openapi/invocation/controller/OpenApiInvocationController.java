package sm.domain.sys.openapi.invocation.controller;

import java.util.Map;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.openapi.common.constant.OpenApiPermission;
import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.invocation.model.form.OpenApiInvocationDetailForm;
import sm.domain.sys.openapi.invocation.service.OpenApiInvocationService;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@RequestMapping("/sys/openapi/invocation")
@Tag(name = "开放平台调用监控", description = "调用日志和统计")
public class OpenApiInvocationController {
    private final OpenApiInvocationService service;

    @PostMapping("/listPage")
    @SaCheckPermission(OpenApiPermission.INVOCATION_LIST)
    public Result<PageData<Map<String, Object>>> invocationList(@RequestBody OpenApiListForm form) {
        return Result.success(service.invocationList(form));
    }

    @GetMapping("/stats")
    @SaCheckPermission(OpenApiPermission.INVOCATION_LIST)
    public Result<Map<String, Object>> invocationStats(@RequestParam(defaultValue = "false") boolean includeOperations) {
        return Result.success(service.invocationStats(includeOperations));
    }

    @PostMapping("/detail")
    @SaCheckPermission(OpenApiPermission.INVOCATION_LIST)
    public Result<Map<String, Object>> invocationDetail(@Valid @RequestBody OpenApiInvocationDetailForm form) {
        return Result.success(service.invocationDetail(form.id(), form.requestTime()));
    }
}
