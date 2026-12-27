package sm.domain.sys.openapi.home.controller;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.openapi.common.constant.OpenApiPermission;
import sm.domain.sys.openapi.home.model.vo.OpenApiApplicationCountVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiCatalogCountVO;
import sm.domain.sys.openapi.home.model.vo.OpenApiInvocationOverviewVO;
import sm.domain.sys.openapi.home.service.OpenApiHomeService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@RequestMapping("/sys/openapi/home")
@Tag(name = "开放平台-首页")
public class OpenApiHomeController {
    private final OpenApiHomeService service;

    @GetMapping("/applications")
    @Operation(summary = "已启用的第三方应用数")
    @SaCheckPermission(OpenApiPermission.APPLICATION_LIST)
    public Result<OpenApiApplicationCountVO> applications() {
        return Result.success(service.applications());
    }

    @GetMapping("/catalog")
    @Operation(summary = "已发布的 API 版本数")
    @SaCheckPermission(OpenApiPermission.CATALOG_LIST)
    public Result<OpenApiCatalogCountVO> catalog() {
        return Result.success(service.catalog());
    }

    @GetMapping("/invocations")
    @Operation(summary = "今日调用概况及近二十四小时趋势、排行与失败记录")
    @SaCheckPermission(OpenApiPermission.INVOCATION_LIST)
    public Result<OpenApiInvocationOverviewVO> invocations() {
        return Result.success(service.invocations());
    }
}
