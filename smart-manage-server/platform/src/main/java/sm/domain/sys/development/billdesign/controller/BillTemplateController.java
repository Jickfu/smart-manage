package sm.domain.sys.development.billdesign.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.model.form.BillTemplateForms;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO;
import sm.domain.sys.development.billdesign.service.BillTemplateService;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class BillTemplateController {
    private final BillTemplateService service;

    @PostMapping("/sys/development/bill-design/templates")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL})
    public Result<List<BillTemplateVO>> templates() {
        return Result.success(service.list());
    }

    @PostMapping("/sys/development/bill-design/copySources")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL})
    public Result<List<BillTemplateVO.Option>> copySources() {
        return Result.success(service.sources());
    }

    @PostMapping("/sys/development/bill-design/previewTemplate")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL})
    public Result<BillTemplateVO.Preview> previewTemplate(@RequestBody BillTemplateForms.Source form) {
        return Result.success(service.preview(form));
    }

    @PostMapping("/sys/development/bill-design/publishTemplate")
    @SaCheckPermission({BillDesignPermission.MANAGE_TEMPLATES, BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL, BillDesignPermission.PUBLISH})
    public Result<Void> publishTemplate(@RequestBody BillTemplateForms.Publish form) {
        service.publish(form);
        return Result.success();
    }

    @PostMapping("/sys/development/bill-design/templateStatus")
    @SaCheckPermission({BillDesignPermission.MANAGE_TEMPLATES, BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL})
    public Result<Void> templateStatus(@RequestBody BillTemplateForms.Status form) {
        service.status(form);
        return Result.success();
    }

    @PostMapping("/sys/development/bill-design/copyDesign")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL, BillDesignPermission.SAVE})
    public Result<Void> copyDesign(@RequestBody BillTemplateForms.Copy form) {
        service.copy(form);
        return Result.success();
    }

    @PostMapping("/sys/development/bill-design/reviewTemplate")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL})
    public Result<BillTemplateVO.Review> reviewTemplate(@RequestBody BillTemplateForms.Update form) {
        return Result.success(service.review(form));
    }

    @PostMapping("/sys/development/bill-design/applyTemplate")
    @SaCheckPermission({BillDesignPermission.TEMPLATES, BillDesignPermission.DETAIL, BillDesignPermission.SAVE})
    public Result<Void> applyTemplate(@RequestBody BillTemplateForms.Update form) {
        service.apply(form);
        return Result.success();
    }
}
