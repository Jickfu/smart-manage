package sm.domain.sys.base.user.apppin.controller;

import java.util.List;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.user.apppin.model.form.UserAppPinForm;
import sm.domain.sys.base.user.apppin.model.vo.PinnedAppVO;
import sm.domain.sys.base.user.apppin.service.UserAppPinService;
import sm.system.response.Result;
import sm.system.security.authorization.PersonalSessionAllowed;

@RestController
@RequiredArgsConstructor
@Tag(name = "用户固定应用", description = "当前登录用户的应用固定配置")
public class UserAppPinController {
    private final UserAppPinService service;

    @PersonalSessionAllowed
    @GetMapping("/sys/base/user/current/app-pins")
    @Operation(summary = "固定应用列表")
    public Result<List<PinnedAppVO>> list(HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return Result.success(service.listCurrentUserPins());
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/app-pins/pin")
    @Operation(summary = "固定应用")
    public Result<String> pin(@RequestBody @Valid UserAppPinForm form) {
        service.pin(form.getAppNumber());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/app-pins/unpin")
    @Operation(summary = "取消固定应用")
    public Result<String> unpin(@RequestBody @Valid UserAppPinForm form) {
        service.unpin(form.getAppNumber());
        return Result.success();
    }
}
