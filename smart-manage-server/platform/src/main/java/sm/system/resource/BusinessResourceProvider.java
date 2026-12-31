package sm.system.resource;

import java.util.List;
import java.util.Optional;

/** 由受信代码解析已经发布的资源。配置目录可包含停用资源，运行操作必须复核当前可用性。 */
public interface BusinessResourceProvider {
    Optional<BusinessResourceRegistration> find(String resourceType);

    List<BusinessResourceRegistration> registrations();
}
