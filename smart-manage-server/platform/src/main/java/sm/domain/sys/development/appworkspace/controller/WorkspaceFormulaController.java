package sm.domain.sys.development.appworkspace.controller;

import java.util.List;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaPublishForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaTestForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceFormulaResultVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceFormulaVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceFormulaService;
import sm.domain.sys.development.formula.contract.FormulaSignature;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
public class WorkspaceFormulaController {
    private final WorkspaceFormulaService service;

    @PostMapping("/sys/development/app-workspace/formulaCatalog")
    @SaCheckPermission(WorkspacePermission.FORMULA_CATALOG)
    public Result<List<FormulaSignature>> formulaCatalog() {
        return Result.success(service.catalog());
    }

    @PostMapping("/sys/development/app-workspace/formulas")
    @SaCheckPermission(WorkspacePermission.FORMULAS)
    public Result<List<WorkspaceFormulaVO>> formulas() {
        return Result.success(service.versions());
    }

    @PostMapping("/sys/development/app-workspace/saveFormula")
    @SaCheckPermission(WorkspacePermission.SAVE_FORMULA)
    public Result<WorkspaceFormulaVO> saveFormula(@RequestBody WorkspaceFormulaForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/sys/development/app-workspace/publishFormula")
    @SaCheckPermission(WorkspacePermission.PUBLISH_FORMULA)
    public Result<WorkspaceFormulaVO> publishFormula(@RequestBody WorkspaceFormulaPublishForm form) {
        return Result.success(service.publish(form));
    }

    @PostMapping("/sys/development/app-workspace/simulateFormula")
    @SaCheckPermission(WorkspacePermission.SIMULATE_FORMULA)
    public Result<List<WorkspaceFormulaResultVO>> simulateFormula(@RequestBody WorkspaceFormulaTestForm form) {
        return Result.success(service.simulate(form));
    }
}
