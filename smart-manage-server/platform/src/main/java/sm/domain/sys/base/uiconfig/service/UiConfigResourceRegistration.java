package sm.domain.sys.base.uiconfig.service;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.uiconfig.constant.UiConfigPermission;
import sm.domain.sys.base.uiconfig.mapper.UiConfigMapper;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.response.ResultEnum;

/** 界面配置资源注册；已生效的界面图片允许登录页公开读取，修改仍要求保存权限。 */
@Component
@RequiredArgsConstructor
final class UiConfigResourceRegistration implements BusinessResourceRegistration, BusinessResourceAccessPolicy {
    static final String RESOURCE_TYPE = "sys.base.ui-config";

    private final UiConfigMapper mapper;

    @Override
    public String resourceType() {
        return RESOURCE_TYPE;
    }

    @Override
    public BusinessResourceAccessPolicy accessPolicy() {
        return this;
    }

    @Override
    public String objectPrefix() {
        return "asset/sys/base/ui-config";
    }

    @Override
    public void requireUploadAllowed() {
        StpUtil.checkPermission(UiConfigPermission.SAVE);
    }

    @Override
    public void requireAllowed(String resourceId, BusinessResourceAction action) {
        if (action != BusinessResourceAction.READ) {
            // 只有配置保存事务能变更正式图片，通用删除不能让当前登录页或工作台引用悬空。
            throw new BizException(ResultEnum.PERMISSION_ERROR, "请通过界面配置维护品牌图片");
        }
        // 公开图片另由固定图片类型接口提供，不开放通用附件列表和元数据。
        StpUtil.checkPermission(UiConfigPermission.DETAIL);
        Long configId;
        try {
            configId = Long.valueOf(resourceId);
        } catch (NumberFormatException exception) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "界面配置资源标识非法");
        }
        if (mapper.selectById(configId) == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "界面配置不存在");
        }
    }
}
