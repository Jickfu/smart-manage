package sm.domain.sys.base.user.controller;

import java.util.List;
import java.util.UUID;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import cn.dev33.satoken.annotation.SaCheckPermission;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.login.service.TemporaryLoginService;
import sm.domain.sys.base.user.constant.UserPermission;
import sm.domain.sys.base.user.model.enums.UserImportMode;
import sm.domain.sys.base.user.model.enums.UserImportTransactionMode;
import sm.domain.sys.base.user.model.form.CurrentOrganizationForm;
import sm.domain.sys.base.user.model.form.CurrentUserAvatarForm;
import sm.domain.sys.base.user.model.form.CurrentUserContactForm;
import sm.domain.sys.base.user.model.form.CurrentUserEmailBindForm;
import sm.domain.sys.base.user.model.form.CurrentUserEmailCodeRequestForm;
import sm.domain.sys.base.user.model.form.CurrentUserEmailPasswordForm;
import sm.domain.sys.base.user.model.form.CurrentUserPasswordForm;
import sm.domain.sys.base.user.model.form.CurrentUserPasswordVerifyForm;
import sm.domain.sys.base.user.model.form.CurrentUserProfileForm;
import sm.domain.sys.base.user.model.form.CurrentUserThemeForm;
import sm.domain.sys.base.user.model.form.CurrentUserUsernameForm;
import sm.domain.sys.base.user.model.form.TemporaryLoginGrantForm;
import sm.domain.sys.base.user.model.form.TemporaryLoginSafeForm;
import sm.domain.sys.base.user.model.form.UserExportForm;
import sm.domain.sys.base.user.model.form.UserListForm;
import sm.domain.sys.base.user.model.form.UserPermissionsForm;
import sm.domain.sys.base.user.model.form.UserRoleAssignmentSaveForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.CurrentOrganizationVO;
import sm.domain.sys.base.user.model.vo.ResetPasswordVO;
import sm.domain.sys.base.user.model.vo.TemporaryLoginGrantVO;
import sm.domain.sys.base.user.model.vo.UserCreateNewDataVO;
import sm.domain.sys.base.user.model.vo.UserDetailVO;
import sm.domain.sys.base.user.model.vo.UserExportResultVO;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;
import sm.domain.sys.base.user.model.vo.UserInfoVO;
import sm.domain.sys.base.user.model.vo.UserListVO;
import sm.domain.sys.base.user.model.vo.UserRoleAssignmentWorkspaceVO;
import sm.domain.sys.base.user.service.UserAuthenticationService;
import sm.domain.sys.base.user.service.UserAuthorizationService;
import sm.domain.sys.base.user.service.UserEmailPasswordService;
import sm.domain.sys.base.user.service.UserExportService;
import sm.domain.sys.base.user.service.UserImportService;
import sm.domain.sys.base.user.service.UserProfileService;
import sm.domain.sys.base.user.service.UserService;
import sm.system.form.IdForm;
import sm.system.form.IdsForm;
import sm.system.response.PageData;
import sm.system.response.Result;
import sm.system.security.authorization.PersonalSessionAllowed;
import sm.system.security.crypto.BrowserPasswordCipher;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;

/**
 * 用户管理
 *
 * @author Chekfu
 */
@RestController
@Tag(name = "用户管理", description = "用户信息管理接口")
@RequiredArgsConstructor
public class UserController {
    private final UserService service;
    private final UserAuthenticationService userAuthenticationService;
    private final UserAuthorizationService userAuthorizationService;
    private final UserProfileService userProfileService;
    private final FileStorageServiceFactory storageFactory;
    private final TemporaryLoginService temporaryLoginService;
    private final BrowserPasswordCipher browserPasswordCipher;
    private final UserEmailPasswordService userEmailPasswordService;
    private final UserImportService userImportService;
    private final UserExportService userExportService;

    @PostMapping("/sys/base/user/export")
    @SaCheckPermission(UserPermission.EXPORT)
    public Result<UserExportResultVO> export(@RequestBody @Valid UserExportForm form) {
        return Result.success(userExportService.export(form));
    }

    @GetMapping("/sys/base/user/import/template")
    @SaCheckPermission(UserPermission.IMPORT)
    public ResponseEntity<byte[]> importTemplate() {
        byte[] content = userImportService.template();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''user-import-template.xlsx")
                .body(content);
    }

    @PostMapping(value = "/sys/base/user/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @SaCheckPermission(UserPermission.IMPORT)
    public Result<UserImportResultVO> importUsers(@RequestParam UUID requestId, @RequestParam("file") MultipartFile file,
            @RequestParam UserImportMode mode, @RequestParam UserImportTransactionMode transactionMode) {
        return Result.success(userImportService.importUsers(requestId, file, mode, transactionMode));
    }

    @PostMapping("/sys/base/user/import/result")
    @SaCheckPermission(UserPermission.IMPORT)
    public Result<UserImportResultVO> importResult(@RequestParam UUID requestId) {
        return Result.success(userImportService.result(requestId));
    }

    @PersonalSessionAllowed
    @GetMapping("/sys/base/user/avatar/{userId}")
    public ResponseEntity<StreamingResponseBody> avatar(@PathVariable Long userId) {
        AttachmentEntity attachment = userProfileService.requireAvatar(userId);
        FileStorageService storage = storageFactory.getService(attachment.getStorageType());
        StreamingResponseBody body = outputStream -> {
            try (java.io.InputStream inputStream = storage.openStream(attachment.getObjectKey())) {
                inputStream.transferTo(outputStream);
            }
        };
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.getMimeType()))
                .contentLength(attachment.getFileSize())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(body);
    }

    @PostMapping("/sys/base/user/listPage")
    @Operation(summary = "用户列表", description = "获取用户分页列表数据")
    @SaCheckPermission(UserPermission.LIST)
    public Result<PageData<UserListVO>> listPage(@RequestBody UserListForm form) {
        return Result.success(service.listPage(form));
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/theme")
    @Operation(summary = "保存个人主题", description = "保存当前登录用户选择的预置主题色")
    public Result<String> updateCurrentTheme(@RequestBody @Valid CurrentUserThemeForm form) {
        userProfileService.updateCurrentTheme(form.getThemeColor());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/permissions")
    @Operation(summary = "用户权限", description = "按前缀获取当前用户权限编码列表")
    public Result<List<String>> permissions(@RequestBody @Valid UserPermissionsForm form) {
        return Result.success(userAuthorizationService.permissions(form.getPrefix()));
    }

    @Operation(summary = "用户详情", description = "按ID查询用户")
    @SaCheckPermission(UserPermission.DETAIL)
    @PostMapping("/sys/base/user/detail")
    public Result<UserDetailVO> detail(@RequestBody @Valid IdForm form) {
        return Result.success(service.detail(form.getId()));
    }

    @PostMapping("/sys/base/user/save")
    @Operation(summary = "保存用户", description = "新增或更新用户")
    @SaCheckPermission(UserPermission.SAVE)
    public Result<Long> saveUser(@RequestBody @Valid UserSaveForm form) {
        return Result.success(service.save(form));
    }

    @PostMapping("/sys/base/user/delete")
    @Operation(summary = "删除用户", description = "按ID删除用户")
    @SaCheckPermission(UserPermission.DELETE)
    public Result<String> deleteUser(@RequestBody @Valid IdForm form) {
        service.deleteById(form.getId());
        return Result.success();
    }

    @PostMapping("/sys/base/user/enable")
    @SaCheckPermission(UserPermission.ENABLE)
    public Result<String> enable(@RequestBody @Valid IdsForm form) {
        service.enable(form.getIds());
        return Result.success();
    }

    @PostMapping("/sys/base/user/disable")
    @SaCheckPermission(UserPermission.DISABLE)
    public Result<String> disable(@RequestBody @Valid IdsForm form) {
        service.disable(form.getIds());
        return Result.success();
    }

    @GetMapping("/sys/base/user/createNewData")
    @Operation(summary = "获取新增默认值", description = "获取用户新增时的默认初始数据")
    @SaCheckPermission(UserPermission.SAVE)
    public Result<UserCreateNewDataVO> createNewData() {
        return Result.success(service.createNewData());
    }

    @Operation(summary = "用户角色分配工作区", description = "查询用户摘要、全部任职组织和各组织精确角色关系")
    @PostMapping("/sys/base/user/roleAssignment/workspace")
    @SaCheckPermission(UserPermission.ASSIGN_ROLES)
    public Result<UserRoleAssignmentWorkspaceVO> roleAssignmentWorkspace(@RequestBody @Valid IdForm form) {
        return Result.success(userAuthorizationService.roleAssignmentWorkspace(form.getId()));
    }

    @Operation(summary = "保存用户角色分配", description = "整体替换用户全部任职组织下的精确角色关系")
    @PostMapping("/sys/base/user/roleAssignment/save")
    @SaCheckPermission(UserPermission.ASSIGN_ROLES)
    public Result<String> saveRoleAssignment(@RequestBody @Valid UserRoleAssignmentSaveForm form) {
        userAuthorizationService.saveRoleAssignment(form);
        return Result.success();
    }

    @PersonalSessionAllowed
    @GetMapping("/sys/base/user/current/organizations")
    @Operation(summary = "当前用户可切换组织", description = "只查询本人有效任职，不变更登录上下文")
    public Result<List<CurrentOrganizationVO>> currentOrganizations(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success(userProfileService.currentOrganizations());
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/organization")
    @Operation(summary = "切换当前组织", description = "切换到当前用户有效任职范围内的组织")
    public Result<String> switchCurrentOrganization(@RequestBody @Valid CurrentOrganizationForm form) {
        userProfileService.switchCurrentOrganization(form.getOrgId());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/profile")
    @Operation(summary = "保存个人资料", description = "当前用户修改姓名、性别和生日")
    public Result<UserInfoVO> updateCurrentProfile(@RequestBody @Valid CurrentUserProfileForm form) {
        userProfileService.updateCurrentProfile(form);
        return Result.success(userProfileService.current());
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/avatar")
    @Operation(summary = "修改个人头像", description = "核对原头像后替换或清除当前用户的头像")
    public Result<UserInfoVO> updateCurrentAvatar(@RequestBody @Valid CurrentUserAvatarForm form) {
        userProfileService.updateCurrentAvatar(form);
        return Result.success(userProfileService.current());
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/contact")
    @Operation(summary = "修改个人联系方式", description = "当前用户通过密码二级认证修改手机号；邮箱使用独立验证绑定接口")
    public Result<UserInfoVO> updateCurrentContact(@RequestBody @Valid CurrentUserContactForm form) {
        userProfileService.updateCurrentContact(form);
        return Result.success(userProfileService.current());
    }

    @PersonalSessionAllowed
    @GetMapping("/sys/base/user/current/password/publicKey")
    @Operation(summary = "个人改密公钥")
    public Result<String> currentPasswordPublicKey(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success(browserPasswordCipher.publicKey());
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/password/verify")
    @Operation(summary = "校验个人原密码", description = "当前用户进入修改密码下一步前校验原密码")
    public Result<String> verifyCurrentPassword(@RequestBody @Valid CurrentUserPasswordVerifyForm form) {
        userProfileService.verifyCurrentPassword(form.getCurrentPassword());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/password")
    @Operation(summary = "修改个人密码", description = "验证原密码后修改当前用户密码")
    public Result<String> updateCurrentPassword(@RequestBody @Valid CurrentUserPasswordForm form) {
        userProfileService.updateCurrentPassword(form);
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/username")
    @Operation(summary = "修改个人用户名", description = "验证原密码后修改用户名，成功后须重新登录")
    public Result<String> renameCurrentUser(@RequestBody @Valid CurrentUserUsernameForm form) {
        userProfileService.renameCurrentUser(form.username(), form.currentPassword());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/password/email/code")
    @Operation(summary = "发送个人改密邮箱验证码")
    public Result<String> requestCurrentPasswordEmailCode() {
        userEmailPasswordService.requestCurrentCode();
        return Result.success("验证码已发送到当前已验证邮箱");
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/password/email")
    @Operation(summary = "通过邮箱验证码修改个人密码")
    public Result<String> updateCurrentPasswordByEmail(
            @RequestBody @Valid CurrentUserEmailPasswordForm form) {
        userEmailPasswordService.changeCurrentPassword(form.getCode(), form.getNewPassword());
        return Result.success();
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/email/code")
    @Operation(summary = "发送新邮箱验证验证码", description = "验证当前密码后向新邮箱发送验证码")
    public Result<String> requestCurrentEmailCode(
            @RequestBody @Valid CurrentUserEmailCodeRequestForm form) {
        userEmailPasswordService.requestEmailBinding(form.getPassword(), form.getEmail());
        return Result.success("验证码已发送到新邮箱");
    }

    @PersonalSessionAllowed
    @PostMapping("/sys/base/user/current/email/bind")
    @Operation(summary = "验证并绑定新邮箱")
    public Result<UserInfoVO> bindCurrentEmail(@RequestBody @Valid CurrentUserEmailBindForm form) {
        userEmailPasswordService.bindCurrentEmail(form.getEmail(), form.getCode());
        return Result.success(userProfileService.current());
    }

    @Operation(summary = "重置用户密码", description = "生成随机临时密码并要求用户登录后修改")
    @PostMapping("/sys/base/user/resetPassword")
    @SaCheckPermission(UserPermission.RESET_PASSWORD)
    public Result<ResetPasswordVO> resetPassword(@RequestBody @Valid IdForm form) {
        return Result.success(userAuthenticationService.resetPassword(form.getId()));
    }

    @GetMapping("/sys/base/user/temporaryLogin/publicKey")
    @SaCheckPermission(UserPermission.TEMPORARY_LOGIN)
    public Result<String> temporaryLoginPublicKey(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        temporaryLoginService.checkAdministrator();
        return Result.success(browserPasswordCipher.publicKey());
    }

    @GetMapping("/sys/base/user/temporaryLogin/safe")
    @SaCheckPermission(UserPermission.TEMPORARY_LOGIN)
    public Result<Boolean> temporaryLoginSafe(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        return Result.success(temporaryLoginService.isSafe());
    }

    @PostMapping("/sys/base/user/temporaryLogin/safe")
    @SaCheckPermission(UserPermission.TEMPORARY_LOGIN)
    public Result<String> openTemporaryLoginSafe(@RequestBody @Valid TemporaryLoginSafeForm form) {
        temporaryLoginService.openSafe(form.getPassword());
        return Result.success();
    }

    @PostMapping("/sys/base/user/temporaryLogin/grant")
    @SaCheckPermission(UserPermission.TEMPORARY_LOGIN)
    public Result<TemporaryLoginGrantVO> createTemporaryLoginGrant(
            @RequestBody @Valid TemporaryLoginGrantForm form) {
        return Result.success(temporaryLoginService.createGrant(form));
    }
}
