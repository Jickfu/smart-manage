package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.fasterxml.jackson.databind.JsonNode;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader.Seat;
import sm.domain.workflow.process.flow.service.DeliveryCompiler.Input;
import sm.system.workflow.WorkflowReview.Sample;

/** 一次批量读取候选范围内相关任职。同一用户可占多个角色，按人去重后才计算表决和自审风险。 */
final class ReviewSeats {
    private record Node(String flow, JsonNode node, FlowRecipients recipients) {
    }

    private static final class Roster {
        private final Set<Long> users = new HashSet<>();
        private final Set<Long> leaders = new HashSet<>();
        private final Map<Long, Set<Long>> roles = new HashMap<>();

        void add(Seat seat) {
            users.add(seat.userId());
            if (seat.leader()) {
                leaders.add(seat.userId());
            }
            if (seat.roleId() != null) {
                roles.computeIfAbsent(seat.roleId(), ignored -> new HashSet<>()).add(seat.userId());
            }
        }

        Set<Long> resolve(FlowRecipients recipients, String label, List<String> issues) {
            var result = new HashSet<>(recipients.users());
            if (!users.containsAll(result)) {
                issues.add(label + " · 指定人员在此组织未有效任职");
                result.retainAll(users);
            }
            for (var role : recipients.roles()) {
                var occupants = roles.get(role);
                if (occupants == null) {
                    issues.add(label + " · 角色没有显式任职成员");
                } else {
                    result.addAll(occupants);
                }
            }
            if (recipients.leaders()) {
                result.addAll(leaders);
            }
            return result;
        }
    }

    private final List<Node> nodes = new ArrayList<>();
    private final Set<Long> users = new TreeSet<>();
    private final Set<Long> roles = new TreeSet<>();
    private final Map<Long, Roster> rosters = new HashMap<>();
    private boolean leaders;

    void collect(Input input) {
        Map<String, String> variables = new HashMap<>();
        for (var variable : input.model().path("variables")) {
            variables.put(variable.path("key").asText(), variable.path("defaultValue").asText());
        }
        for (var node : input.model().path("nodes")) {
            String type = node.path("type").asText();
            if (!Set.of("manual", "approval", "message").contains(type)) {
                continue;
            }
            var recipients = FlowRecipients.of(node, variables);
            if ("message".equals(type) && recipients.empty()) {
                continue;
            }
            nodes.add(new Node(input.code(), node, recipients));
            users.addAll(recipients.users());
            roles.addAll(recipients.roles());
            leaders |= recipients.leaders();
        }
    }

    void inspect(OrganizationMemberReader members, Map<String, Set<Long>> scopes, Map<Long, String> names, List<Sample> samples,
            List<String> details, List<String> issues, ReviewEvidence evidence) {
        var orgIds = new TreeSet<Long>();
        scopes.values().forEach(orgIds::addAll);
        for (var sample : samples) {
            if (sample.orgId() != null && sample.applicantId() != null) {
                orgIds.add(sample.orgId());
                users.add(sample.applicantId());
            }
        }
        FlowRules.check(users.size() + roles.size() <= 12000, "参与人引用过多");
        for (var seat : members.resolveSeats(orgIds, users, roles, leaders)) {
            // 按查询的组织、人员、角色顺序冻结任职与授权关系。删除后重建同一组关系也要重新核对。
            evidence.add("assignment", seat);
            rosters.computeIfAbsent(seat.orgId(), ignored -> new Roster()).add(seat);
        }
        for (var node : nodes) {
            for (var orgId : scopes.getOrDefault(node.flow(), Set.of())) {
                String label = node.flow() + " · " + names.get(orgId) + " · 节点 " + node.node().path("name").asText();
                var roster = rosters.getOrDefault(orgId, new Roster());
                var occupants = roster.resolve(node.recipients(), label, issues);
                if (node.recipients().leaders() && roster.leaders.isEmpty()) {
                    details.add(label + " · 组织负责人空岗");
                }
                if (occupants.isEmpty()) {
                    issues.add(label + " · 没有合格办理人");
                } else if (occupants.size() > 500 && !"message".equals(node.node().path("type").asText())) {
                    issues.add(label + " · 办理人数超过500");
                } else {
                    details.add(label + " · 有效参与人 " + occupants.size() + " 人");
                }
            }
        }
    }

    void applicant(Sample sample) {
        if (sample.applicantId() != null) {
            var roster = rosters.get(sample.orgId());
            FlowRules.check(roster != null && roster.users.contains(sample.applicantId()), "申请人未在选定组织有效任职");
        }
    }

    void selfReview(String flow, Sample sample, List<String> visited, List<String> details) {
        if (sample.applicantId() == null) {
            return;
        }
        for (var item : nodes) {
            var node = item.node();
            if (!item.flow().equals(flow) || !"approval".equals(node.path("type").asText()) || !visited.contains(node.path("id").asText())) {
                continue;
            }
            var occupants = rosters.get(sample.orgId()).resolve(item.recipients(), "", new ArrayList<>());
            if (!occupants.contains(sample.applicantId())) {
                continue;
            }
            String mode = node.path("mode").asText("FIRST");
            if (occupants.size() == 1 || !Set.of("FIRST", "ANY").contains(mode)) {
                details.add("自审提示 · " + flow + " 节点 " + node.path("name").asText() + " 包含申请人本人票，请复核");
            }
        }
    }
}
