package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.mapper.BillResourceMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceProvider;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.response.ResultEnum;

/** 每次按平台发布记录解析，跨实例无需重启。对象存储位置只使用服务端分配的设计主键。 */
@Component
@RequiredArgsConstructor
class BillResourceProvider implements BusinessResourceProvider {
    private static final String PREFIX = "biz/bill-record/";
    private final BillResourceMapper mapper;
    private final ObjectProvider<BusinessResourceRegistry> registry;
    private final ObjectProvider<BillAttachmentAccess> attachments;

    void validate(BillDefinitionForm model) {
        registry.getObject().requireAvailable(model.objectKey(), PREFIX);
    }

    @Override
    public Optional<BusinessResourceRegistration> find(String resourceType) {
        return BillChecks.designKey(resourceType)
                ? Optional.ofNullable(mapper.resource(resourceType)).map(this::registration)
                : Optional.empty();
    }

    @Override
    public List<BusinessResourceRegistration> registrations() {
        return mapper.resources().stream().map(this::registration).toList();
    }

    private BusinessResourceRegistration registration(BillResourceMapper.Resource resource) {
        Set<String> actions = resource.actions() == null ? Set.of() : BillDataPolicy.scopeActions(List.of(resource.actions().split(",")));
        return new Registration(resource.objectKey(), resource.name(), resource.enabled(), PREFIX + resource.id(), actions, resource.attachments(), attachments);
    }

    private record Registration(String resourceType, String resourceName, boolean enabled, String objectPrefix, Set<String> dataScopeActions,
            boolean supportsAttachments, ObjectProvider<BillAttachmentAccess> attachments) implements BusinessResourceRegistration {
        @Override
        public boolean supportsDataScope() {
            return !dataScopeActions.isEmpty();
        }

        private BillAttachmentAccess attachmentAccess() {
            if (!supportsAttachments) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "该单据未启用附件");
            }
            return attachments.getObject();
        }

        @Override
        public BusinessResourceAccessPolicy accessPolicy() {
            return attachmentAccess().policy(resourceType);
        }

        @Override
        public void requireUploadAllowed() {
            attachmentAccess().requireUploadAllowed(resourceType);
        }
    }
}
