package sm.domain.workflow.process.flow.service;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;

/** 运行期与候选审核以相同规则展开指定人员、参与人变量、显式角色及负责人。 */
record FlowRecipients(Set<Long> users, Set<Long> roles, boolean leaders) {
    private static Set<Long> ids(JsonNode rows) {
        Set<Long> result = new LinkedHashSet<>();
        for (JsonNode row : rows) {
            check(row.asLong() > 0, "人员或角色标识无效");
            result.add(row.asLong());
        }
        return result;
    }

    static FlowRecipients of(JsonNode node, Map<String, ?> values) {
        var participants = ids(node.path("userIds"));
        if (has(node, "participantVariable")) {
            Object supplied = values.get(node.path("participantVariable").asText());
            if (supplied != null) {
                for (String raw : supplied.toString().split(",")) {
                    if (raw.trim().matches("[1-9][0-9]{0,18}")) {
                        try {
                            participants.add(Long.valueOf(raw.trim()));
                        } catch (NumberFormatException overflow) {
                            // 超出 Long 范围的标识与不存在的人员一样不构成席位。无人时仍须创建可改派的待办。
                            continue;
                        }
                    }
                }
            }
        }
        return new FlowRecipients(participants, ids(node.path("roleIds")), node.path("leaders").asBoolean());
    }

    boolean empty() {
        return users.isEmpty() && roles.isEmpty() && !leaders;
    }
}
