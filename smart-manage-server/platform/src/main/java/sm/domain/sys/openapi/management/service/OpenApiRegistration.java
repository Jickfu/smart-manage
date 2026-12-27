package sm.domain.sys.openapi.management.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.system.openapi.OpenApiOperation;
import sm.system.openapi.OpenApiOperationRegistry;

/** 发布记录与当前装配注册的代码是否一致，和管理员设置的发布状态相互独立。 */
record OpenApiRegistration(String status, String reason, OpenApiOperation operation) {
    static OpenApiRegistration check(OpenApiOperationRegistry registry, OpenApiReleaseEntity release) {
        return compare(registry.findByKey(release.getOperationKey()), release);
    }

    // 正式调用已按请求路由解析出操作，仍要核对其稳定标识和版本，避免执行错误的发布契约。
    static OpenApiRegistration compare(OpenApiOperation operation, OpenApiReleaseEntity release) {
        if (operation == null) {
            return new OpenApiRegistration("MISSING", "未找到对应的代码注册", null);
        }
        List<String> differences = new ArrayList<>();
        if (!Objects.equals(release.getOperationKey(), operation.operationKey())) {
            differences.add("操作标识");
        }
        if (!Objects.equals(release.getApiNumber(), operation.apiNumber())) {
            differences.add("API 编码");
        }
        if (!Objects.equals(release.getApiVersion(), operation.apiVersion())) {
            differences.add("API 版本");
        }
        if (!Objects.equals(release.getHttpMethod(), operation.httpMethod())) {
            differences.add("请求方式");
        }
        if (!Objects.equals(release.getPath(), operation.path())) {
            differences.add("请求路径");
        }
        if (!differences.isEmpty()) {
            return new OpenApiRegistration("MISMATCH", String.join("、", differences) + "与代码注册不一致", null);
        }
        return new OpenApiRegistration("MATCHED", null, operation);
    }

    boolean matched() {
        return "MATCHED".equals(status);
    }
}
