package sm.domain.sys.base.motto.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.motto.constant.MottoPermission;
import sm.domain.sys.base.motto.model.form.MottoDeleteForm;
import sm.domain.sys.base.motto.model.form.MottoListForm;
import sm.domain.sys.base.motto.model.form.MottoSaveForm;
import sm.domain.sys.base.motto.model.vo.MottoPeriodCountVO;
import sm.domain.sys.base.motto.model.vo.MottoVO;
import sm.domain.sys.base.motto.service.MottoService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.security.authorization.PersonalSessionAllowed;

@RestController
@RequiredArgsConstructor
public class MottoController {
    private final MottoService service;

    /** 头像入口仅需登录。时段由服务端确定，只返回一条正文，没有可用箴言时返回空数据。 */
    @PostMapping("/sys/base/motto/current")
    @PersonalSessionAllowed
    public Result<String> current() {
        return Result.success(service.current());
    }

    @PostMapping("/sys/base/motto/listPage")
    @SaCheckPermission(MottoPermission.LIST)
    public Result<PageData<MottoVO>> listPage(@RequestBody MottoListForm form) {
        return Result.success(service.listPage(form));
    }

    @PostMapping("/sys/base/motto/periodCounts")
    @SaCheckPermission(MottoPermission.LIST)
    public Result<List<MottoPeriodCountVO>> periodCounts() {
        return Result.success(service.periodCounts());
    }

    @PostMapping("/sys/base/motto/detail")
    @SaCheckPermission(MottoPermission.DETAIL)
    public Result<MottoVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/sys/base/motto/save")
    @SaCheckPermission(MottoPermission.SAVE)
    public Result<Long> save(@RequestBody @Valid MottoSaveForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/sys/base/motto/delete")
    @SaCheckPermission(MottoPermission.DELETE)
    public Result<String> delete(@RequestBody @Valid MottoDeleteForm form) {
        service.delete(form);
        return Result.success();
    }
}
