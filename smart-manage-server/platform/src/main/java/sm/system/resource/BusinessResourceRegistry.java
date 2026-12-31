package sm.system.resource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.tika.Tika;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/**
 * 轻量业务资源注册表。只负责稳定类型到授权策略的路由，不反射或推断业务权限。
 */
@Component
public class BusinessResourceRegistry {
    private static final Tika MIME_DETECTOR = new Tika();
    private static final Pattern RESOURCE_TYPE_PATTERN = Pattern.compile(
            "^[a-z][a-z0-9_-]*(\\.[a-z][a-z0-9_-]*){2,}$");
    private final List<BusinessResourceProvider> providers;
    private final Map<String, BusinessResourceRegistration> registrationByType;
    private final AttachmentUploadPolicyProvider attachmentUploadPolicyProvider;

    public BusinessResourceRegistry(List<BusinessResourceRegistration> registrations,
            AttachmentUploadPolicyProvider attachmentUploadPolicyProvider) {
        this(registrations, attachmentUploadPolicyProvider, List.of());
    }

    @Autowired
    public BusinessResourceRegistry(List<BusinessResourceRegistration> registrations,
            AttachmentUploadPolicyProvider attachmentUploadPolicyProvider, List<BusinessResourceProvider> providers) {
        this.providers = List.copyOf(providers);
        this.attachmentUploadPolicyProvider = attachmentUploadPolicyProvider;
        Map<String, BusinessResourceRegistration> registeredDefinitions = new HashMap<>();
        Set<String> objectPrefixes = new HashSet<>();
        for (BusinessResourceRegistration registration : registrations) {
            String resourceType = registration.resourceType();
            if (resourceType == null || !RESOURCE_TYPE_PATTERN.matcher(resourceType).matches()) {
                throw new IllegalStateException("业务资源类型必须使用 domain.application.resource 格式: " + resourceType);
            }
            if (registration.accessPolicy() == null) {
                throw new IllegalStateException("业务资源缺少授权策略: " + resourceType);
            }
            if (registeredDefinitions.putIfAbsent(resourceType, registration) != null) {
                throw new IllegalStateException("业务资源类型重复注册: " + resourceType);
            }
            String objectPrefix = registration.objectPrefix();
            if (objectPrefix == null || !objectPrefix.matches("^(biz|asset)/[a-z0-9_/-]+$")
                    || objectPrefix.contains("..") || !objectPrefixes.add(objectPrefix)) {
                throw new IllegalStateException("业务资源对象前缀非法或重复: " + objectPrefix);
            }
        }
        registrationByType = Map.copyOf(registeredDefinitions);
    }

    public void requireRegistered(String resourceType) {
        policy(resourceType);
    }

    public void requireAllowed(String resourceType, String resourceId, BusinessResourceAction action) {
        if (resourceId == null || resourceId.isBlank()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "附件缺少业务资源归属");
        }
        policy(resourceType).requireAllowed(resourceId, action);
    }

    /** 具备按文件授权能力的业务核实具体文件与单据轮次，其他单据沿用资源级授权。 */
    public void requireAttachmentAllowed(String resourceType, String resourceId, Long attachmentId, BusinessResourceAction action) {
        if (resourceId == null || resourceId.isBlank() || attachmentId == null) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "附件缺少业务资源归属");
        }
        if (policy(resourceType) instanceof AttachmentResourceAccessPolicy attachmentPolicy) {
            attachmentPolicy.requireAttachmentAllowed(resourceId, attachmentId, action);
        } else {
            requireAllowed(resourceType, resourceId, action);
        }
    }

    /** 空 Optional 表示该业务以平台附件映射作为当前列表，无需额外筛选。 */
    public java.util.Optional<Set<Long>> selectedAttachmentIds(String resourceType, String resourceId) {
        if (policy(resourceType) instanceof AttachmentResourceAccessPolicy attachmentPolicy) {
            return java.util.Optional.of(attachmentPolicy.selectedAttachmentIds(resourceId));
        }
        return java.util.Optional.empty();
    }

    /** 仅维护独立选材的业务需要同步删除，其他业务以平台映射为准。 */
    public void removeAttachmentSelection(String resourceType, String resourceId, Long attachmentId) {
        if (policy(resourceType) instanceof AttachmentResourceAccessPolicy attachmentPolicy) {
            attachmentPolicy.removeAttachmentSelection(resourceId, attachmentId);
        }
    }

    /** 返回本次校验依据的策略，保证上传完成时使用同一版本的临时有效期。 */
    public AttachmentUploadPolicy validateUpload(String resourceType, MultipartFile file) {
        BusinessResourceRegistration registration = registration(resourceType);
        if (!registration.enabled()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "业务资源已停用");
        }
        registration.requireUploadAllowed();
        AttachmentUploadPolicy policy = attachmentUploadPolicyProvider.uploadPolicy();
        if (file == null || file.isEmpty() || file.getSize() > policy.maxUploadBytes()) {
            throw new BizException(ResultEnum.FILE_TOO_LARGE, "上传文件为空或超过全局限制");
        }
        String originalName = file.getOriginalFilename();
        String extension = originalName != null && originalName.contains(".")
                ? originalName.substring(originalName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)
                : "";
        if (!policy.allowedExtensions().contains(extension)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "文件扩展名不在允许范围内");
        }
        String mimeType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!policy.allowedMimeTypes().contains(mimeType)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "文件 MIME 类型不在允许范围内");
        }
        String detectedMime = detectMime(file);
        if (detectedMime == null || !policy.allowedMimeTypes().contains(detectedMime)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "文件内容与允许的 MIME 类型不匹配");
        }
        if (!detectedMime.equals(mimeType)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "文件扩展名、声明 MIME 与实际内容不一致");
        }
        return policy;
    }

    public String objectPrefix(String resourceType) {
        BusinessResourceRegistration registration = registration(resourceType);
        return registration.objectPrefix();
    }

    public void requireDataScopeAction(String resourceType, String action) {
        var resource = registration(resourceType);
        if (!resource.enabled()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "业务资源已停用");
        }
        requireAction(resource, action);
    }

    public void requireConfigurableAction(String resourceType, String action) {
        requireAction(registration(resourceType), action);
    }

    private static void requireAction(BusinessResourceRegistration resource, String action) {
        if (!resource.supportsDataScope() || action == null || !resource.dataScopeActions().contains(action)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "业务资源未声明该数据权限操作");
        }
    }

    public Set<String> dataScopeActions(String resourceType) {
        var resource = registration(resourceType);
        if (!resource.supportsDataScope()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "业务资源未启用数据权限");
        }
        return resource.dataScopeActions();
    }

    public record ScopeResource(String name, boolean enabled, Set<String> actions) {
    }

    /** 角色编辑和授权说明按一次查询所得的同一发布版本展示名称、状态和操作。 */
    public Map<String, ScopeResource> scopeResources() {
        var catalog = new java.util.TreeMap<String, ScopeResource>();
        var resources = new ArrayList<>(registrationByType.values());
        providers.forEach(provider -> resources.addAll(provider.registrations()));
        var keys = new HashSet<String>();
        var prefixes = new HashSet<String>();
        for (var resource : resources) {
            if (!keys.add(resource.resourceType()) || !prefixes.add(resource.objectPrefix())) {
                throw conflict();
            }
            if (resource.supportsDataScope()) {
                catalog.put(resource.resourceType(), new ScopeResource(resource.resourceName(), resource.enabled(), Set.copyOf(resource.dataScopeActions())));
            }
        }
        return catalog;
    }

    /** 正式发布和导包预检都不能覆盖随代码交付的业务资源。 */
    public void requireAvailable(String resourceType, String prefixRoot) {
        if (registrationByType.containsKey(resourceType) || registrationByType.values().stream().anyMatch(item -> item.objectPrefix().startsWith(prefixRoot))) {
            throw conflict();
        }
    }

    private static BizException conflict() {
        return new BizException(ResultEnum.UNIQUE_CONFLICT, "业务资源类型或存储前缀重复");
    }

    private String detectMime(MultipartFile file) {
        try (java.io.InputStream inputStream = file.getInputStream()) {
            // Tika 同时参考文件内容和原始文件名，可扩展识别类型而无需修改注册表代码。
            return MIME_DETECTOR.detect(inputStream, file.getOriginalFilename()).toLowerCase(Locale.ROOT);
        } catch (IOException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "无法读取上传文件内容");
        }
    }

    private BusinessResourceAccessPolicy policy(String resourceType) {
        return registration(resourceType).accessPolicy();
    }

    private BusinessResourceRegistration registration(String resourceType) {
        if (resourceType != null && RESOURCE_TYPE_PATTERN.matcher(resourceType).matches()) {
            var current = registrationByType.get(resourceType);
            for (var provider : providers) {
                var resolved = provider.find(resourceType);
                if (resolved.isPresent()) {
                    if (current != null || !resourceType.equals(resolved.get().resourceType())) {
                        throw conflict();
                    }
                    current = resolved.get();
                }
            }
            if (current != null) {
                return current;
            }
        }
        throw new BizException(ResultEnum.PERMISSION_ERROR, "未注册的业务资源类型");
    }
}
