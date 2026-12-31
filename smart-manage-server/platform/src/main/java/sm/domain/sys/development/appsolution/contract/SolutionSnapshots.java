package sm.domain.sys.development.appsolution.contract;

import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

/** 已核验方案详情权限后读发布清单，不暴露资源正文和环境设置。 */
public interface SolutionSnapshots {
    JsonNode release(long solutionId, String release);

    Map<Long, JsonNode> latest(Set<String> applications);
}
