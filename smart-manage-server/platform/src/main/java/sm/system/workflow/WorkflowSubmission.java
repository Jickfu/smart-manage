package sm.system.workflow;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** 调用方在锁定业务单据后提交，组织、申请人和快照都来自服务端已校验的单据。 */
public interface WorkflowSubmission {
    Long submit(Command command);

    static String fingerprint(Object form) {
        // 以强类型表单和排序后的 Map 计算指纹，JSON 属性顺序不影响同一命令重放。
        var canonical = tools.jackson.databind.json.JsonMapper.builder()
                .enable(tools.jackson.databind.MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(tools.jackson.databind.SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonical.writeValueAsBytes(form)));
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new IllegalStateException(failure);
        }
    }

    /** 业务模块完成原单列表授权后，按本页活动轮次批量查询办理进度。 */
    Map<Long, Progress> currentRounds(String businessType, List<Long> instanceIds);
    @Schema(description = "当前轮次的办理进度")
    record Progress(@Schema(description = "提交轮次") Integer round,
            @Schema(description = "实例状态或审批结果") String state,
            @Schema(description = "当前节点名称") String currentNode) {
    }

    /** 仅返回当前申请人的幂等提交结果；没有已提交结果时返回 null。 */
    Receipt findSubmission(UUID requestId, String requestDigest);

    /** 按当前参与身份查看本轮审批材料，不能据此获得原单编辑权。 */
    String snapshot(String businessType, Long businessId, Long instanceId);

    /** 业务方仅传入引用同一份材料的轮次，任一轮符合当前参与资格即可读取该材料。 */
    boolean canReadAny(String businessType, Long businessId, List<Long> instanceIds);

    /** 原单入口必须先校验业务访问权限及数据范围，再读取该单据的轮次。 */
    List<Round> listBusinessRounds(String businessType, Long businessId);

    @Schema(description = "业务单据的流程轮次摘要")
    record Round(@Schema(description = "流程实例标识") Long instanceId,
            @Schema(description = "流程定义标识") Long definitionId,
            @Schema(description = "流程状态或结果") String state,
            @Schema(description = "是否为活动轮次") boolean active,
            @Schema(description = "当前节点名称") String currentNode,
            @Schema(description = "发起时间") LocalDateTime createTime) {
    }

    record Receipt(String businessType, Long businessId, Long instanceId) {
    }

    record Command(String businessType, Long businessId, String number, Long orgId, Long applicantId,
            UUID requestId, String requestDigest, String snapshot, Map<String, Object> variables) {
    }
}
