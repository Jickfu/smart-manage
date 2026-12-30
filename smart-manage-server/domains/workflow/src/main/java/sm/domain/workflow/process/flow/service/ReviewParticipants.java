package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.service.DeliveryCompiler.Input;
import sm.domain.workflow.process.flow.service.DeliveryParticipants.Kind;
import sm.domain.workflow.process.flow.service.DeliveryParticipants.Slot;
import sm.system.workflow.WorkflowReview.Mapping;
import sm.system.workflow.WorkflowReview.Reference;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 按引用种类和来源编码合并所有使用位置。建议只用于展示，候选图仅回填明确选择且仍有效的目标标识。 */
final class ReviewParticipants {
    private record Key(String kind, String number) {
        String label() {
            return ("ROLE".equals(kind) ? "角色 " : "人员 ") + number;
        }
    }

    private record Usage(String flow, Slot slot, List<Key> keys) {
    }

    private record Target(Long id, String number, String name) {
    }

    private final List<Usage> usages = new ArrayList<>();
    private final Map<Key, Set<String>> locations = new LinkedHashMap<>();
    private final Map<String, Set<String>> unresolved = new HashMap<>();
    private final Map<Long, String> applicantNames = new TreeMap<>();
    private final List<Reference> references = new ArrayList<>();
    private final UserReferenceReader users;
    private final RoleReferenceReader roles;

    ReviewParticipants(UserReferenceReader users, RoleReferenceReader roles) {
        this.users = users;
        this.roles = roles;
    }

    void collect(Input input) {
        var slots = new DeliveryParticipants(input.model(), users, roles).slots();
        var entries = new ArrayList<Usage>();
        for (var slot : slots) {
            String kind = slot.kind() == Kind.ROLE ? "ROLE" : "USER";
            var keys = slot.takeNumbers().stream().map(number -> new Key(kind, number)).distinct().toList();
            entries.add(new Usage(input.code(), slot, keys));
        }
        for (var entry : entries) {
            for (var key : entry.keys()) {
                locations.computeIfAbsent(key, ignored -> new LinkedHashSet<>()).add(input.code() + " · " + entry.slot().location());
            }
        }
        usages.addAll(entries);
    }

    void bind(Settings settings, List<String> issues, ReviewEvidence evidence) {
        check(locations.size() <= 10000, "交付的参与人引用过多");
        var selected = new HashMap<Key, Long>();
        var people = new TreeSet<Long>();
        var groups = new TreeSet<Long>();
        for (Mapping mapping : settings.mappings()) {
            var key = new Key(mapping.kind(), mapping.number());
            if (!locations.containsKey(key)) {
                issues.add(key.label() + " 不在当前流程的引用清单中");
            } else if (mapping.targetId() != null) {
                check(selected.putIfAbsent(key, mapping.targetId()) == null, key.label() + " 重复映射");
                ("ROLE".equals(key.kind()) ? groups : people).add(mapping.targetId());
            }
        }
        var suggestions = new HashMap<Key, Target>();
        var actors = new HashMap<Long, Target>();
        var roleTargets = new HashMap<Long, Target>();
        for (var role : roles.references(groups, numbers("ROLE")).values()) {
            var target = new Target(role.id(), role.number(), role.name());
            roleTargets.put(role.id(), target);
            suggestions.put(new Key("ROLE", role.number()), target);
        }
        var applicants = new TreeSet<Long>();
        settings.samples().forEach(sample -> {
            if (sample.applicantId() != null) {
                applicants.add(sample.applicantId());
            }
        });
        people.addAll(applicants);
        people.addAll(users.enabledIdsByNumbers(numbers("USER")).values());
        for (var person : users.findByIds(people).values()) {
            if (person.enabled()) {
                var target = new Target(person.id(), person.number(), person.name());
                actors.put(person.id(), target);
                suggestions.put(new Key("USER", person.number()), target);
            }
        }
        for (var id : applicants) {
            var actor = actors.get(id);
            if (actor != null) {
                applicantNames.put(id, actor.name());
                evidence.add("applicant", actor);
            } else {
                issues.add("样例申请人不存在或已停用，请重新选择");
            }
        }
        var targets = new HashMap<Key, Target>();
        locations.forEach((key, uses) -> {
            var suggestion = suggestions.get(key);
            var id = selected.get(key);
            var target = ("ROLE".equals(key.kind()) ? roleTargets : actors).get(id);
            if (target == null) {
                issues.add(key.label() + (id == null ? " 尚未确认目标映射" : " 映射的目标不存在或已停用") + " · " + uses.iterator().next());
            } else {
                targets.put(key, target);
                evidence.add("mapping", key, target);
            }
            references.add(new Reference(key.kind(), key.number(), List.copyOf(uses), suggestion == null ? null : suggestion.id(),
                    suggestion == null ? null : suggestion.name(), target == null ? null : target.name()));
        });
        for (var usage : usages) {
            var slot = usage.slot();
            var idNames = new LinkedHashMap<Long, String>();
            for (var key : usage.keys()) {
                var target = targets.get(key);
                if (target != null) {
                    idNames.put(target.id(), target.name());
                } else {
                    // 未映射时继续核对服务和连线，但不模拟有效参与席位。
                    var nodes = unresolved.computeIfAbsent(usage.flow(), ignored -> new LinkedHashSet<>());
                    if (slot.kind() != Kind.VARIABLE) {
                        nodes.add(slot.owner().path("id").asText());
                    }
                }
            }
            slot.assign(List.copyOf(idNames.keySet()), idNames);
        }
    }

    private Set<String> numbers(String kind) {
        return locations.keySet().stream().filter(key -> key.kind().equals(kind)).map(Key::number).collect(Collectors.toSet());
    }

    List<Reference> references() {
        return references;
    }

    Map<Long, String> applicantNames() {
        return applicantNames;
    }

    Set<String> unresolved(String code) {
        return unresolved.getOrDefault(code, Set.of());
    }

    boolean resolved(String code) {
        return !unresolved.containsKey(code);
    }
}
