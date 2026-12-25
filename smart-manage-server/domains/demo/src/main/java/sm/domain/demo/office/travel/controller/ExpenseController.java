package sm.domain.demo.office.travel.controller;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.demo.office.travel.constant.ExpensePermission;
import sm.domain.demo.office.travel.model.form.ExpenseListForm;
import sm.domain.demo.office.travel.model.form.ExpenseSaveForm;
import sm.domain.demo.office.travel.model.vo.ExpenseDetailVO;
import sm.domain.demo.office.travel.service.TravelService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;

@RestController
@RequiredArgsConstructor
@RequestMapping("/demo/office/expense")
public class ExpenseController {
    private final TravelService service;
    @PostMapping("/listPage")
    @SaCheckPermission(ExpensePermission.LIST)
    public Result<PageData<ExpenseDetailVO>> listPage(@RequestBody @Valid ExpenseListForm form) {
        return Result.success(service.expenses(form));
    }

    @PostMapping("/detail")
    @SaCheckPermission(ExpensePermission.DETAIL)
    public Result<ExpenseDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.expenseDetail(form.getId()));
    }

    @PostMapping("/save")
    @SaCheckPermission(ExpensePermission.SAVE)
    public Result<Long> save(@RequestBody @Valid ExpenseSaveForm form) {
        return Result.success(service.saveExpense(form));
    }
}
