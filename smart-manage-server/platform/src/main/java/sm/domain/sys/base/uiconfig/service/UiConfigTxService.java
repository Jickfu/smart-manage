package sm.domain.sys.base.uiconfig.service;

import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.uiconfig.mapper.UiConfigMapper;
import sm.domain.sys.base.uiconfig.model.entity.UiConfigEntity;
import sm.domain.sys.base.uiconfig.model.form.UiConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 界面配置事务服务 —— 所有写操作在类级别事务中执行
 *
 * @author Chekfu
 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class UiConfigTxService {
    private final UiConfigMapper mapper;
    private final AttachmentService attachmentService;

    /** 图片确认和单例配置写入使用同一事务。 */
    public Long save(UiConfigSaveForm form, Long reservedId) {
        var replaced = new LinkedHashSet<Long>();
        UiConfigEntity entity;
        if (form.getId() != null) {
            entity = mapper.selectById(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "界面配置不存在");
            }
            if (form.getVersion() == null || !Objects.equals(entity.getVersion(), form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "界面配置已被其他用户修改，请刷新后重试");
            }
            replaced.add(entity.getLoginBannerAttachmentId());
            replaced.add(entity.getLoginLogoAttachmentId());
            replaced.add(entity.getHeaderLogoAttachmentId());
            replaced.remove(null);
        } else {
            if (mapper.selectCount(null) > 0) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "界面配置为单例，不能重复新增");
            }
            entity = new UiConfigEntity();
            entity.setId(reservedId);
        }
        entity.setPageTitle(form.getPageTitle());
        entity.setSystemName(form.getSystemName());
        entity.setLoginBanner(form.getLoginBanner());
        entity.setLoginLogo(form.getLoginLogo());
        entity.setHeaderLogo(form.getHeaderLogo());
        entity.setLoginBannerAttachmentId(form.getLoginBannerAttachmentId());
        entity.setLoginLogoAttachmentId(form.getLoginLogoAttachmentId());
        entity.setHeaderLogoAttachmentId(form.getHeaderLogoAttachmentId());
        entity.setWatermarkEnabled(form.getWatermarkEnabled());
        entity.setWatermarkContent(normalizeWatermarkContent(form.getWatermarkContent()));
        entity.setWatermarkShowName(form.getWatermarkShowName());
        entity.setWatermarkShowPhone(form.getWatermarkShowPhone());
        entity.setWatermarkShowEmail(form.getWatermarkShowEmail());
        entity.setWatermarkShowNumber(form.getWatermarkShowNumber());
        entity.setWatermarkShowRootOrg(form.getWatermarkShowRootOrg());
        entity.setWatermarkGapX(form.getWatermarkGapX());
        entity.setWatermarkGapY(form.getWatermarkGapY());
        entity.setWatermarkFontSize(form.getWatermarkFontSize());
        if (form.getId() == null) {
            if (mapper.insert(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.PERSISTENCE_ERROR, "新增数据失败");
            }
        } else {
            if (mapper.updateById(entity) != 1) {
                throw new BizException(sm.system.response.ResultEnum.DATA_CONFLICT, "数据已被其他用户修改");
            }
        }
        // 先以配置版本取得写入权。新图确认和旧图待删除标记一起提交，实际文件只在提交后删除。
        synchronizeImages(form, reservedId, replaced);
        return entity.getId();
    }

    /** 临时图片确认必须参与界面配置写事务，任一数据库写入失败时整体回滚。 */
    private void synchronizeImages(UiConfigSaveForm form, Long configId, LinkedHashSet<Long> replaced) {
        LinkedHashSet<Long> attachmentIds = new LinkedHashSet<>();
        if (form.getLoginBannerAttachmentId() != null) {
            attachmentIds.add(form.getLoginBannerAttachmentId());
        }
        if (form.getLoginLogoAttachmentId() != null) {
            attachmentIds.add(form.getLoginLogoAttachmentId());
        }
        if (form.getHeaderLogoAttachmentId() != null) {
            attachmentIds.add(form.getHeaderLogoAttachmentId());
        }
        // 同一图片可用于多个位置，最后一处引用移除后才能清理。
        replaced.removeAll(attachmentIds);
        try {
            if (!attachmentIds.isEmpty()) {
                AttachmentPromoteCommand promoteCommand = new AttachmentPromoteCommand();
                promoteCommand.setAttachmentIds(List.copyOf(attachmentIds));
                promoteCommand.setBizType(UiConfigResourceRegistration.RESOURCE_TYPE);
                promoteCommand.setBizId(String.valueOf(configId));
                promoteCommand.setUploadSessions(form.getAttachmentUploadSessions());
                attachmentService.promoteForAggregate(promoteCommand);
            }
            for (Long attachmentId : replaced) {
                attachmentService.requireAggregateAttachment(attachmentId, UiConfigResourceRegistration.RESOURCE_TYPE, String.valueOf(configId));
                attachmentService.deleteForAggregate(attachmentId);
            }
        } catch (IOException exception) {
            throw new BizException(ResultEnum.CONFIG_ERROR, "界面图片更新失败");
        }
    }

    private String normalizeWatermarkContent(String content) {
        if (content == null || content.isBlank()) {
            return null;
        }
        return content.trim();
    }

}
