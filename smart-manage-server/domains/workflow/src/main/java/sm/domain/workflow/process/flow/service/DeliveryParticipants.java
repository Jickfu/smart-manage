package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;

/** 固定参与人按业务编码离开来源库。候选匹配仅供本次内存校验，不会形成授权或待办。 */
final class DeliveryParticipants {
    private final List<Slot> slots = new ArrayList<>();
    private final UserReferenceReader users;
    private final RoleReferenceReader roles;

    enum Kind {
        USER("人员", "userIds", "userNumbers"), ROLE("角色", "roleIds", "roleNumbers"), VARIABLE("人员变量", "defaultValue", "participantNumbers");

        private final String label;
        private final String local;
        private final String portable;

        Kind(String label, String local, String portable) {
            this.label = label;
            this.local = local;
            this.portable = portable;
        }
    }

    record Slot(ObjectNode owner, String location, Kind kind) {
        void assign(List<Long> ids, Map<Long, String> names) {
            if (kind == Kind.VARIABLE) {
                owner.put(kind.local, ids.stream().map(String::valueOf).collect(Collectors.joining(",")));
                return;
            }
            var array = owner.putArray(kind.local);
            for (var id : ids) {
                array.add(id.toString());
                owner.withObjectProperty("displayNames").put(id.toString(), names.get(id));
            }
        }

        List<Long> takeIds() {
            JsonNode raw = owner.remove(kind.local);
            if (kind == Kind.VARIABLE) {
                // 人员变量的文本默认值是逗号分隔的人员标识。脚本生成或空来源均无法静态确认。
                check(raw != null && raw.isTextual() && !raw.asText().isBlank(), location + " 缺少明确的人员来源");
                var ids = new ArrayList<Long>();
                for (String element : raw.asText().split(",", -1)) {
                    try {
                        long id = Long.parseLong(element.trim());
                        check(id > 0 && Long.toString(id).equals(element.trim()), location + " 存在无法识别的人员");
                        ids.add(id);
                    } catch (NumberFormatException error) {
                        throw FlowRules.invalid(location + " 存在无法识别的人员");
                    }
                }
                return ids;
            }
            // 来源已通过图结构校验。
            return raw.valueStream().map(JsonNode::asLong).toList();
        }

        List<String> takeNumbers() {
            var raw = owner.remove(kind.portable);
            check(raw != null && raw.isArray() && (kind != Kind.VARIABLE || !raw.isEmpty()), location + " 缺少有效的" + kind.label + "编码列表");
            var values = new ArrayList<String>();
            for (var number : raw) {
                check(number.isTextual() && !number.asText().isBlank() && !number.asText().contains("\u0000"), location + " 的" + kind.label + "编码无效");
                values.add(number.asText());
            }
            return values;
        }

        void inspect(List<String> numbers, Set<String> matches, List<String> details, List<String> issues) {
            for (String number : numbers) {
                String item = location + " · " + kind.label + " " + number;
                if (!matches.contains(number)) {
                    issues.add(item + (kind == Kind.ROLE ? " 在目标环境不存在" : " 在目标环境不存在或已禁用"));
                } else {
                    details.add(item + " · 同编码候选，待确认");
                }
            }
        }
    }

    DeliveryParticipants(ObjectNode graph, UserReferenceReader users, RoleReferenceReader roles) {
        this.users = users;
        this.roles = roles;
        var variables = new HashSet<String>();
        for (var node : graph.path("nodes")) {
            for (var kind : List.of(Kind.USER, Kind.ROLE)) {
                if (node.has(kind.local) || node.has(kind.portable)) {
                    slots.add(new Slot((ObjectNode) node, "节点 " + node.path("name").asText() + "（" + node.path("id").asText() + "）", kind));
                }
            }
            if (has(node, "participantVariable")) {
                variables.add(node.path("participantVariable").asText());
            }
        }
        for (var variable : graph.path("variables")) {
            var key = variable.path("key").asText();
            if (variables.contains(key)) {
                slots.add(new Slot((ObjectNode) variable, "变量 " + key, Kind.VARIABLE));
            } else {
                check(!variable.has(Kind.VARIABLE.portable), "变量 " + key + " 未用于参与人");
            }
        }
    }

    List<Slot> slots() {
        return List.copyOf(slots);
    }

    void export() {
        var values = slots.stream().map(Slot::takeIds).toList();
        var userNumbers = users.findByIds(distinct(values, false)).values().stream().filter(UserReference::enabled)
                .collect(Collectors.toMap(UserReference::id, UserReference::number));
        var roleNumbers = roles.numbersByIds(distinct(values, true));
        for (int index = 0; index < slots.size(); index++) {
            Slot slot = slots.get(index);
            var result = slot.owner().putArray(slot.kind().portable);
            var numbers = slot.kind() == Kind.ROLE ? roleNumbers : userNumbers;
            for (Long id : values.get(index)) {
                String number = numbers.get(id);
                check(number != null && !number.isBlank(), slot.location() + " 的" + slot.kind().label + "已失效，无法导出");
                result.add(number);
            }
        }
    }

    Set<String> preview(List<String> details, List<String> issues, boolean sameRelease) {
        var values = slots.stream().map(Slot::takeNumbers).toList();
        // 同版复核仍编译原始服务契约。来源编码可能已经在目标端映射到其他编码，不能重新以同码匹配误报缺项。
        if (!sameRelease) {
            var userNumbers = users.findEnabledNumbers(distinct(values, false));
            var roleNumbers = roles.findNumbers(distinct(values, true));
            for (int index = 0; index < slots.size(); index++) {
                Slot slot = slots.get(index);
                slot.inspect(values.get(index), slot.kind() == Kind.ROLE ? roleNumbers : userNumbers, details, issues);
            }
        }
        var declared = new HashSet<String>();
        for (int index = 0; index < slots.size(); index++) {
            Slot slot = slots.get(index);
            if (slot.kind() != Kind.VARIABLE && !values.get(index).isEmpty()) {
                declared.add(slot.owner().path("id").asText());
            }
        }
        return declared;
    }

    private <Type> Set<Type> distinct(List<List<Type>> values, boolean role) {
        var keys = new LinkedHashSet<Type>();
        for (int index = 0; index < slots.size(); index++) {
            if ((slots.get(index).kind() == Kind.ROLE) == role) {
                keys.addAll(values.get(index));
            }
        }
        check(keys.size() <= 10000, "单个流程的参与人引用过多");
        return keys;
    }
}
