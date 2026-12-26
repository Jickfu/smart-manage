package sm.domain.sys.base.org.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.org.constant.OrgPermission;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.form.OrgListForm;
import sm.domain.sys.base.org.model.form.OrgParentListForm;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.model.form.OrgStatusForm;
import sm.domain.sys.base.org.model.vo.OrgDetailVO;
import sm.domain.sys.base.org.model.vo.OrgImpactVO;
import sm.domain.sys.base.org.model.vo.OrgListVO;
import sm.domain.sys.base.org.model.vo.OrgOptionVO;
import sm.domain.sys.base.org.model.vo.OrgTreeVO;
import sm.domain.sys.base.org.service.OrgImpactService;
import sm.domain.sys.base.org.service.OrgService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class OrgController {
    private final OrgService service;
    private final OrgImpactService impactService;

    @PostMapping("/sys/base/org/listPage")
    @SaCheckPermission(OrgPermission.LIST)
    public Result<PageData<OrgListVO>> listPage(@RequestBody OrgListForm form) {
        return Result.success(service.listPage(form));
    }

    @PostMapping("/sys/base/org/parentListPage")
    @SaCheckPermission(OrgPermission.SAVE)
    public Result<PageData<OrgListVO>> parentListPage(@RequestBody OrgParentListForm form) {
        return Result.success(service.parentListPage(form));
    }

    @GetMapping("/sys/base/org/tree")
    @SaCheckPermission(OrgPermission.LIST)
    public Result<List<OrgTreeVO>> tree(@RequestParam(defaultValue = "false") boolean showArchived) {
        return Result.success(service.tree(showArchived));
    }

    @PostMapping("/sys/base/org/detail")
    @SaCheckPermission(OrgPermission.DETAIL)
    public Result<OrgDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/sys/base/org/save")
    @SaCheckPermission(OrgPermission.SAVE)
    public Result<Long> save(@RequestBody @Valid OrgSaveForm form) {
        return Result.success(service.save(form));
    }

    @GetMapping("/sys/base/org/options")
    public Result<List<OrgOptionVO>> options() {
        return Result.success(service.options());
    }

    @PostMapping("/sys/base/org/previewSave")
    @SaCheckPermission(OrgPermission.SAVE)
    public Result<OrgImpactVO> previewSave(@RequestBody @Valid OrgSaveForm form) {
        return Result.success(impactService.previewSave(form));
    }

    @PostMapping("/sys/base/org/previewEnable")
    @SaCheckPermission(OrgPermission.ENABLE)
    public Result<OrgImpactVO> previewEnable(@RequestBody @Valid OrgStatusForm form) {
        return Result.success(impactService.previewStatus(form, OrgStatusAction.ENABLE));
    }

    @PostMapping("/sys/base/org/previewDisable")
    @SaCheckPermission(OrgPermission.DISABLE)
    public Result<OrgImpactVO> previewDisable(@RequestBody @Valid OrgStatusForm form) {
        return Result.success(impactService.previewStatus(form, OrgStatusAction.DISABLE));
    }

    @PostMapping("/sys/base/org/previewArchive")
    @SaCheckPermission(OrgPermission.ARCHIVE)
    public Result<OrgImpactVO> previewArchive(@RequestBody @Valid OrgStatusForm form) {
        return Result.success(impactService.previewStatus(form, OrgStatusAction.ARCHIVE));
    }

    @PostMapping("/sys/base/org/previewUnarchive")
    @SaCheckPermission(OrgPermission.UNARCHIVE)
    public Result<OrgImpactVO> previewUnarchive(@RequestBody @Valid OrgStatusForm form) {
        return Result.success(impactService.previewStatus(form, OrgStatusAction.UNARCHIVE));
    }

    @PostMapping("/sys/base/org/enable")
    @SaCheckPermission(OrgPermission.ENABLE)
    public Result<String> enable(@RequestBody @Valid OrgStatusForm form) {
        service.enable(form);
        return Result.success();
    }

    @PostMapping("/sys/base/org/disable")
    @SaCheckPermission(OrgPermission.DISABLE)
    public Result<String> disable(@RequestBody @Valid OrgStatusForm form) {
        service.disable(form);
        return Result.success();
    }

    @PostMapping("/sys/base/org/archive")
    @SaCheckPermission(OrgPermission.ARCHIVE)
    public Result<String> archive(@RequestBody @Valid OrgStatusForm form) {
        service.archive(form);
        return Result.success();
    }

    @PostMapping("/sys/base/org/unarchive")
    @SaCheckPermission(OrgPermission.UNARCHIVE)
    public Result<String> unarchive(@RequestBody @Valid OrgStatusForm form) {
        service.unarchive(form);
        return Result.success();
    }
}
