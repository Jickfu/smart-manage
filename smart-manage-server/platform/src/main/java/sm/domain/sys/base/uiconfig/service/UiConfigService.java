package sm.domain.sys.base.uiconfig.service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.model.entity.AttachmentEntity;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.uiconfig.converter.UiConfigConverter;
import sm.domain.sys.base.uiconfig.mapper.UiConfigMapper;
import sm.domain.sys.base.uiconfig.model.entity.UiConfigEntity;
import sm.domain.sys.base.uiconfig.model.form.UiConfigSaveForm;
import sm.domain.sys.base.uiconfig.model.vo.UiConfigDetailVO;
import sm.domain.sys.base.uiconfig.model.vo.UiConfigLoginVO;
import sm.domain.sys.base.uiconfig.model.vo.UiConfigWorkspaceVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/**
 * 界面配置服务
 *
 * @author Chekfu
 */
@Service
@RequiredArgsConstructor
public class UiConfigService {
    private static final String LOGIN_BANNER_IMAGE = "login-banner";
    private static final String LOGIN_LOGO_IMAGE = "login-logo";
    private static final String HEADER_LOGO_IMAGE = "header-logo";
    private static final String PUBLIC_IMAGE_PATH = "/sys/base/ui-config/image/";
    private final UiConfigMapper mapper;
    private final UiConfigTxService txService;
    private final UiConfigConverter converter;
    private final AttachmentService attachmentService;

    /** 单例管理页读取；尚未配置时返回可直接编辑的空对象。 */
    public UiConfigDetailVO singleton() {
        List<UiConfigEntity> entityList = mapper.selectList(null);
        if (entityList.isEmpty()) {
            return new UiConfigDetailVO();
        }
        return assembleDetailVO(entityList.get(0));
    }

    /** 每次直读已提交配置，并按消费端明确筛选输出字段。 */
    public UiConfigLoginVO getLoginConfig() {
        return converter.toLoginVO(singleton());
    }

    public UiConfigWorkspaceVO getWorkspaceConfig() {
        return converter.toWorkspaceVO(singleton());
    }

    /** 公开读取当前生效的品牌图片；只允许按固定图片类型访问当前配置绑定的正式附件。 */
    public AttachmentEntity requireActiveImage(String imageType) {
        List<UiConfigEntity> entityList = mapper.selectList(null);
        if (entityList.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "界面配置不存在");
        }
        UiConfigEntity config = entityList.get(0);
        Long attachmentId = switch (imageType) {
            case LOGIN_BANNER_IMAGE -> config.getLoginBannerAttachmentId();
            case LOGIN_LOGO_IMAGE -> config.getLoginLogoAttachmentId();
            case HEADER_LOGO_IMAGE -> config.getHeaderLogoAttachmentId();
            default -> throw new BizException(ResultEnum.PARAM_ERROR, "不支持的界面图片类型");
        };
        if (attachmentId == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "界面图片未配置");
        }
        return attachmentService.requireAggregateAttachment(
                attachmentId, UiConfigResourceRegistration.RESOURCE_TYPE, String.valueOf(config.getId()));
    }

    // 图片绑定请求包含临时上传会话，只审计保存操作和结果。
    @BizLog(value = "保存界面配置", recordRequest = false)
    public Long save(UiConfigSaveForm form) {
        Long configId = form.getId() == null ? IdWorker.getId() : form.getId();
        return txService.save(form, configId);
    }

    /** 品牌图片通过固定类型读取，缓存标记采用配置变更时间，不将附件标识带入公开地址。 */
    private UiConfigDetailVO assembleDetailVO(UiConfigEntity entity) {
        UiConfigDetailVO detail = converter.toDetailVO(entity);
        List<Long> attachmentIds = java.util.stream.Stream.of(
                entity.getLoginBannerAttachmentId(),
                entity.getLoginLogoAttachmentId(),
                entity.getHeaderLogoAttachmentId())
                .filter(java.util.Objects::nonNull)
                .toList();
        Map<Long, AttachmentReference> attachmentMap = attachmentService.listByIds(attachmentIds).stream()
                .collect(Collectors.toMap(AttachmentReference::getId, Function.identity()));
        var changedAt = entity.getUpdateTime() == null ? entity.getCreateTime() : entity.getUpdateTime();
        String revision = changedAt == null ? "" : "?v=" + changedAt.atZone(BusinessTime.ZONE).toInstant().toEpochMilli();
        if (entity.getLoginBannerAttachmentId() != null) {
            Long attachmentId = entity.getLoginBannerAttachmentId();
            detail.setLoginBanner(resolveUrl(attachmentMap, attachmentId, LOGIN_BANNER_IMAGE, revision));
        }
        if (entity.getLoginLogoAttachmentId() != null) {
            Long attachmentId = entity.getLoginLogoAttachmentId();
            detail.setLoginLogo(resolveUrl(attachmentMap, attachmentId, LOGIN_LOGO_IMAGE, revision));
        }
        if (entity.getHeaderLogoAttachmentId() != null) {
            Long attachmentId = entity.getHeaderLogoAttachmentId();
            detail.setHeaderLogo(resolveUrl(attachmentMap, attachmentId, HEADER_LOGO_IMAGE, revision));
        }
        return detail;
    }

    private String resolveUrl(Map<Long, AttachmentReference> attachmentMap, Long attachmentId, String imageType, String revision) {
        AttachmentReference attachment = attachmentMap.get(attachmentId);
        return attachment == null ? null : PUBLIC_IMAGE_PATH + imageType + revision;
    }
}
