package sm.domain.sys.base.menu.controller;

import java.util.List;

import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import sm.domain.sys.base.menu.constant.MenuPermission;
import sm.domain.sys.base.menu.model.form.MenuCommandForm;
import sm.domain.sys.base.menu.model.form.MenuListForm;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.domain.sys.base.menu.model.form.MenuSelectForm;
import sm.domain.sys.base.menu.model.form.MenuStatusForm;
import sm.domain.sys.base.menu.model.form.MenuTreeListForm;
import sm.domain.sys.base.menu.model.form.UserMenusByAppIdForm;
import sm.domain.sys.base.menu.model.form.UserMenusByAppNumberForm;
import sm.domain.sys.base.menu.model.vo.MenuCatalogNodeVO;
import sm.domain.sys.base.menu.model.vo.MenuCreateNewDataVO;
import sm.domain.sys.base.menu.model.vo.MenuDetailVO;
import sm.domain.sys.base.menu.model.vo.MenuListVO;
import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;
import sm.domain.sys.base.menu.model.vo.MenuSelectVO;
import sm.domain.sys.base.menu.model.vo.MenuTreeVO;
import sm.domain.sys.base.menu.model.vo.MenuVO;
import sm.domain.sys.base.menu.service.MenuService;
import sm.system.form.IdForm;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.security.context.CurrentUserContext;

/**
 * 菜单管理
 *
 * @author Chekfu
 */
@RestController
@Tag(name = "菜单管理", description = "菜单信息管理接口")
@RequiredArgsConstructor
public class MenuController {
    private final CurrentUserContext currentUserContext;
    private final MenuService service;

    @Operation(summary = "菜单列表", description = "获取菜单分页列表数据")
    @PostMapping("/sys/base/menu/listPage")
    @SaCheckPermission(MenuPermission.LIST)
    public Result<PageData<MenuListVO>> listPage(@RequestBody MenuListForm form) {
        return Result.success(service.listPage(form));
    }

    @Operation(summary = "按应用查询菜单", description = "获取指定应用下用于构建管理树的全部菜单")
    @PostMapping("/sys/base/menu/listByApp")
    @SaCheckPermission(MenuPermission.LIST)
    public Result<List<MenuTreeVO>> listByApp(@RequestBody @Valid UserMenusByAppIdForm form) {
        return Result.success(service.listByApp(form.getAppId()));
    }

    @Operation(summary = "菜单树形列表", description = "按领域或应用获取分组、页面层级数据")
    @PostMapping("/sys/base/menu/listTree")
    @SaCheckPermission(MenuPermission.LIST)
    public Result<List<MenuTreeVO>> listTree(@RequestBody MenuTreeListForm form) {
        return Result.success(service.listTree(form));
    }

    @Operation(summary = "菜单管理范围树", description = "获取领域和应用两级目录")
    @GetMapping("/sys/base/menu/catalog")
    @SaCheckPermission(MenuPermission.LIST)
    public Result<List<MenuCatalogNodeVO>> catalog() {
        return Result.success(service.catalog());
    }

    @Operation(summary = "菜单选择", description = "基础资料选择：获取菜单分页列表数据")
    @PostMapping("/sys/base/menu/select")
    @SaCheckPermission(MenuPermission.SELECT)
    public Result<PageData<MenuSelectVO>> select(@RequestBody MenuSelectForm form) {
        return Result.success(service.select(form));
    }

    @Operation(summary = "菜单编辑选择所属应用")
    @PostMapping("/sys/base/menu/appOptions")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<PageData<MenuReferenceVO>> appOptions(@RequestBody MenuOptionForm form) {
        return Result.success(service.appOptions(form));
    }

    @Operation(summary = "菜单编辑选择应用下的可见功能")
    @PostMapping("/sys/base/menu/featureOptions")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<PageData<MenuReferenceVO>> featureOptions(@RequestBody MenuOptionForm form) {
        return Result.success(service.featureOptions(form));
    }

    @Operation(summary = "菜单编辑选择应用或功能入口权限")
    @PostMapping("/sys/base/menu/permissionOptions")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<PageData<MenuReferenceVO>> permissionOptions(@RequestBody MenuOptionForm form) {
        return Result.success(service.permissionOptions(form));
    }

    @Operation(summary = "菜单编辑选择应用下的启用分组")
    @PostMapping("/sys/base/menu/parentOptions")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<PageData<MenuReferenceVO>> parentOptions(@RequestBody MenuOptionForm form) {
        return Result.success(service.parentOptions(form));
    }

    @Operation(summary = "用户菜单", description = "获取当前用户在应用下的菜单树")
    @PostMapping("/sys/base/menu/getUserMenusByAppId")
    public Result<MenuVO> getUserMenusByAppId(@RequestBody @Valid UserMenusByAppIdForm form) {
        return Result.success(service.getUserMenusByAppId(currentUserContext.getUserId(), form.getAppId()));
    }

    @Operation(summary = "用户菜单（按应用编号）", description = "获取当前用户在应用下的菜单树（按 t_sys_app.number）")
    @PostMapping("/sys/base/menu/getUserMenusByAppNumber")
    public Result<MenuVO> getUserMenusByAppNumber(@RequestBody @Valid UserMenusByAppNumberForm form) {
        return Result.success(service.getUserMenusByAppNumber(currentUserContext.getUserId(), form.getNumber()));
    }

    @Operation(summary = "菜单详情", description = "按ID查询菜单")
    @SaCheckPermission(MenuPermission.DETAIL)
    @PostMapping("/sys/base/menu/detail")
    public Result<MenuDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/sys/base/menu/save")
    @Operation(summary = "保存菜单", description = "新增或更新菜单")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<Long> save(@Valid @RequestBody MenuSaveForm form) {
        return Result.success(service.save(form));
    }

    @GetMapping("/sys/base/menu/createNewData")
    @Operation(summary = "获取新增默认值", description = "获取菜单新增时的默认初始数据")
    @SaCheckPermission(MenuPermission.SAVE)
    public Result<MenuCreateNewDataVO> createNewData() {
        return Result.success(service.createNewData());
    }

    @PostMapping("/sys/base/menu/delete")
    @Operation(summary = "删除菜单", description = "按ID和版本删除单个菜单，不级联删除子页面")
    @SaCheckPermission(MenuPermission.DELETE)
    public Result<String> delete(@RequestBody @Valid MenuCommandForm form) {
        service.deleteById(form);
        return Result.success();
    }

    @PostMapping("/sys/base/menu/enable")
    @SaCheckPermission(MenuPermission.ENABLE)
    public Result<String> enable(@RequestBody @Valid MenuStatusForm form) {
        service.enable(form.items());
        return Result.success();
    }

    @PostMapping("/sys/base/menu/disable")
    @SaCheckPermission(MenuPermission.DISABLE)
    public Result<String> disable(@RequestBody @Valid MenuStatusForm form) {
        service.disable(form.items());
        return Result.success();
    }
}
