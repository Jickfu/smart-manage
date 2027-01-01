package sm.domain.workflow.process.flow.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import sm.domain.workflow.process.flow.model.vo.SimulationVO;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.FieldType;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;
import static sm.domain.workflow.process.flow.service.FlowRules.invalid;
import static sm.domain.workflow.process.flow.service.FlowRules.matches;
import static sm.domain.workflow.process.flow.service.FlowRules.number;
import static sm.domain.workflow.process.flow.service.FlowRules.read;
import static sm.domain.workflow.process.flow.service.FlowRules.text;
import static sm.domain.workflow.process.flow.service.FlowRules.textProperties;
import static sm.domain.workflow.process.flow.service.FlowRules.validate;
import static sm.domain.workflow.process.flow.service.FlowRules.variables;
import static sm.domain.workflow.process.flow.service.FlowRules.vote;

/** 从发布模型构造只读执行图。布局和显示文本均不参与选路。 */
final class FlowGraph {
    private static final int SCHEMA_VERSION = 2;
    private static final Map<String, String> LEGACY_SERVICE_FIELDS = Map.of(
            "action", "service", "actionInputs", "serviceInputs", "actionOutput", "serviceOutput");
    private final JsonNode graph;
    private final String businessRevision;
    private final String approvalViewKey;
    private final Map<String, JsonNode> nodes = new LinkedHashMap<>();
    private final Map<String, List<JsonNode>> lines = new HashMap<>();
    private final Map<String, FieldType> fields;
    private final Set<String> participantVariables = new HashSet<>();
    private final Set<String> businessFields;
    private final Map<String, Map<String, FieldType>> detailFields;
    private final Map<String, ServiceBinding> services = new HashMap<>();
    private final Map<String, String> serviceRoutes = new HashMap<>();
    private String start;
    private record Visit(String node, boolean approved, boolean afterLegacyService) {
    }
    private static final Set<String> NODE_TYPES = Set.of("start", "end", "approval", "manual", "gateway", "script", "service", "message");
    private static final Set<String> PORTS = Set.of("top", "right", "bottom", "left");

    // 格式版本与发布序号独立。未声明版本的模型属于首版，历史发布记录只在内存中转换。
    static ObjectNode readModel(String model) {
        var source = read(model);
        check(source.isObject(), "流程模型格式无效");
        var version = source.path("schemaVersion");
        boolean legacy = version.isMissingNode() || version.isNumber() && version.decimalValue().compareTo(BigDecimal.ONE) == 0;
        check(legacy || version.isNumber() && version.decimalValue().compareTo(BigDecimal.valueOf(SCHEMA_VERSION)) == 0, "不支持此流程模型格式版本，请检查设计器与服务端版本");
        for (var node : source.path("nodes")) {
            if (node instanceof ObjectNode object) {
                normalizeServiceFields(object, legacy);
            }
        }
        for (var edge : source.path("edges")) {
            if (edge.has("condition")) {
                FlowRules.prepareCondition(edge.path("condition"), 0);
            }
        }
        return ((ObjectNode) source).put("schemaVersion", SCHEMA_VERSION);
    }

    // 只转换节点属性，保留脚本正文、变量名、参数名和节点 ID。混用版本时拒绝覆盖一方的绑定。
    private static void normalizeServiceFields(ObjectNode node, boolean legacy) {
        String type = node.path("type").asText();
        if (!legacy) {
            check(!"action".equals(type) && LEGACY_SERVICE_FIELDS.keySet().stream().noneMatch(node::has), "当前流程格式不支持旧版业务服务字段");
            return;
        }
        check(!"service".equals(type) && LEGACY_SERVICE_FIELDS.values().stream().noneMatch(node::has), "首版流程不能使用新版业务服务字段");
        if ("action".equals(type)) {
            node.put("type", "service");
        }
        LEGACY_SERVICE_FIELDS.forEach((previous, current) -> {
            if (node.has(previous)) {
                node.set(current, node.remove(previous));
            }
        });
    }

    static String versionedModel(String model) {
        return FlowRules.write(designView(model));
    }

    private static ObjectNode designView(String model) {
        var source = readModel(model);
        source.remove("approvalViewKey");
        return source;
    }

    // 版本只能由发布时解析出来，不能将历史记录上的绑定写回草稿。
    static String draftModel(String model) {
        return FlowRules.write(readDraft(model));
    }

    private static ObjectNode readDraft(String model) {
        var source = readModel(model);
        check(!source.has("businessRevision"), "单据版本只能由服务端发布时指定");
        check(!source.has("approvalViewKey"), "审批材料视图只能由服务端发布时指定");
        for (JsonNode node : source.path("nodes")) {
            check(!node.has("serviceRevision"), "业务服务版本只能由服务端发布时指定");
        }
        return source;
    }

    /** 发布快照独立于可继续编辑的草稿，保留当前单据与每一个服务各自的版本。 */
    String publication() {
        var release = (ObjectNode) graph.deepCopy();
        if (approvalViewKey != null) {
            release.put("approvalViewKey", text(approvalViewKey, "审批材料视图", 256));
        }
        if (businessRevision != null) {
            release.put("businessRevision", text(businessRevision, "单据版本", 256));
        }
        for (var node : release.path("nodes")) {
            var binding = services.get(node.path("id").asText());
            if (binding != null && binding.service().revision() != null) {
                ((ObjectNode) node).put("serviceRevision", text(binding.service().revision(), "业务服务版本", 256));
            }
        }
        return FlowRules.write(release);
    }

    static String withoutScriptSource(String model) {
        var source = designView(model);
        for (JsonNode node : source.path("nodes")) {
            if (node instanceof ObjectNode object) {
                object.remove("script");
            }
        }
        return FlowRules.write(source);
    }

    // 草稿允许缺少必填业务属性，但必须能被设计器重新载入。X6 的节点和边共用标识空间。
    static void validateStructure(String model) {
        validateStructure(readModel(model));
    }

    private static void validateStructure(JsonNode source) {
        check(source.path("nodes").isArray() && source.path("nodes").size() <= 200
                && source.path("edges").isArray() && source.path("edges").size() <= 600, "请检查图形及规模");
        check(!source.has("variables") || source.path("variables").isArray(), "变量声明格式无效");
        for (var variable : source.path("variables")) {
            check(variable.isObject() && variable.path("key").isTextual(), "变量声明格式无效");
            textProperties(variable, "name", "type", "source", "defaultValue");
            check(!variable.has("allowNotice") || variable.path("allowNotice").isBoolean(), "变量的通知选项无效");
        }
        Set<String> nodeIds = new HashSet<>();
        for (var node : source.path("nodes")) {
            check(nodeIds.add(identifier(node)), "节点标识重复");
            check(NODE_TYPES.contains(node.path("type").asText()) && node.path("name").isTextual(), "节点类型或名称无效");
            check(validPoint(node), "节点位置无效");
            textProperties(node, "mode", "participantVariable", "message", "enterMessage", "leaveMessage", "script", "service", "output");
            ServiceBinding.validateStructure(node);
            for (String option : List.of("messageTemplate", "enterMessageTemplate", "leaveMessageTemplate")) {
                check(!node.has(option) || node.path(option).isBoolean(), "消息模板选项无效");
            }
            if (node.has("displayNames")) {
                check(node.path("displayNames").isObject(), "人员显示名称格式无效");
                for (var name : node.path("displayNames")) {
                    check(name.isTextual(), "人员显示名称应为文本");
                }
            }
            for (String field : List.of("userIds", "roleIds")) {
                if (node.has(field)) {
                    check(node.path(field).isArray(), "人员或角色配置应为列表");
                    for (var value : node.path(field)) {
                        check(value.isTextual() && value.asText().matches("[1-9][0-9]{0,18}") && value.asLong() > 0, "人员或角色标识无效");
                    }
                }
            }
            check(!node.has("leaders") || node.path("leaders").isBoolean(), "组织负责人选项无效");
        }
        Set<String> ids = new HashSet<>(nodeIds);
        for (var edge : source.path("edges")) {
            check(ids.add(identifier(edge)), "节点与连线标识不能重复");
            for (String end : List.of("source", "target")) {
                check(edge.path(end).isTextual() && nodeIds.contains(edge.path(end).asText()), "连线端点不存在");
                String port = end + "Port";
                check(!edge.has(port) || PORTS.contains(edge.path(port).asText()), "连线连接点无效");
            }
            textProperties(edge, "label");
            check(!edge.has("priority") || edge.path("priority").isInt(), "连线优先级必须是整数");
            check(!edge.has("isDefault") || edge.path("isDefault").isBoolean(), "缺省线标志无效");
            check(!edge.has("vertices") || edge.path("vertices").isArray(), "连线折点格式无效");
            for (var point : edge.path("vertices")) {
                check(validPoint(point), "连线折点位置无效");
            }
        }
    }

    private static String identifier(JsonNode cell) {
        JsonNode id = cell.path("id");
        check(id.isTextual() && id.asText().equals(text(id.asText(), "图形标识", 100)), "图形标识无效");
        return id.asText();
    }

    private static boolean validPoint(JsonNode point) {
        return point.path("x").isNumber() && Double.isFinite(point.path("x").asDouble())
                && point.path("y").isNumber() && Double.isFinite(point.path("y").asDouble());
    }

    static boolean restricted(String model) {
        for (JsonNode node : readModel(model).path("nodes")) {
            if (Set.of("script", "service").contains(node.path("type").asText()) || has(node, "service") || has(node, "script")
                    || NoticeTemplate.enabled(node, "message") || NoticeTemplate.enabled(node, "enterMessage") || NoticeTemplate.enabled(node, "leaveMessage")) {
                return true;
            }
        }
        return false;
    }

    FlowGraph(WorkflowBusiness business, String model) {
        this(business, model, List.of(business));
    }

    FlowGraph(WorkflowBusiness business, String model, Collection<WorkflowBusiness> providers) {
        this(business, readDraft(model));
        compile(business, selectable(providers), false, Set.of());
    }

    private static Function<String, WorkflowBusiness> selectable(Collection<WorkflowBusiness> providers) {
        return key -> providers.stream().filter(candidate -> key.equals(candidate.key())).findFirst()
                .orElseThrow(() -> invalid("业务服务所属单据不可用"));
    }

    static FlowGraph forPublication(WorkflowBusiness business, String model, Function<String, WorkflowBusiness> providers) {
        return resolve(business, readDraft(model), providers, false, Set.of());
    }

    /** 仅校验交付图。固定参与人以业务编码声明，目标匹配异常单独上报，不让缺少角色掩盖另一处字段或服务错误。 */
    static FlowGraph forDelivery(WorkflowBusiness business, String model, Function<String, WorkflowBusiness> providers, Set<String> participantNodes) {
        return resolve(business, readDraft(model), providers, false, participantNodes);
    }

    // 已发布的旧版业务服务只有本单据编码，不含绑定。禁止新草稿借旧格式绕过参数检查。
    static FlowGraph released(WorkflowBusiness business, String model, Function<String, WorkflowBusiness> providers) {
        var snapshot = readModel(model);
        WorkflowBusiness source = business;
        if (snapshot.has("businessRevision")) {
            String revision = snapshot.path("businessRevision").textValue();
            check(revision != null && !revision.isBlank(), "原单据版本无效");
            if (!revision.equals(business.revision())) {
                source = business.releasedBusiness(revision);
                check(source != null && business.key().equals(source.key()) && revision.equals(source.revision()), "原单据版本已失效");
            }
        } else {
            check(business.revision() == null, "已发布流程缺少单据版本");
        }
        return resolve(source, snapshot, providers, true, Set.of());
    }

    // 同一张单据的多个节点共用一次目录解析，避免在编译途中混用不同的发布版本。
    private static FlowGraph resolve(WorkflowBusiness source, ObjectNode snapshot, Function<String, WorkflowBusiness> providers, boolean released, Set<String> participantNodes) {
        var resolved = new HashMap<String, WorkflowBusiness>();
        resolved.put(source.key(), source);
        var compiled = new FlowGraph(source, snapshot);
        compiled.compile(source, owner -> resolved.computeIfAbsent(owner, providers), released, participantNodes);
        return compiled;
    }

    // 单节点试算允许流程图尚未连完，仅共用字段和变量声明，不把试算模型用于运行。
    private FlowGraph(WorkflowBusiness business, JsonNode model) {
        graph = model;
        businessRevision = business.revision();
        approvalViewKey = business.approvalViewKey();
        fields = new HashMap<>(business.conditionFields());
        detailFields = business.detailFields();
        var sources = new HashSet<>(fields.keySet());
        for (String key : detailFields.keySet()) {
            check(sources.add(key), "明细集合与单据字段重名");
        }
        businessFields = Set.copyOf(sources);
        check(graph.path("nodes").isArray() && graph.path("nodes").size() <= 200 && graph.path("edges").isArray() && graph.path("edges").size() <= 600, "请检查图形及规模");
        for (JsonNode variable : graph.path("variables")) {
            String key = variable.path("key").asText();
            check(key.matches("[a-zA-Z][a-zA-Z0-9_]{0,63}") && !fields.containsKey(key) && !detailFields.containsKey(key), "变量名重复或无效：" + key);
            String type = variable.path("type").asText();
            check(Set.of("NUMBER", "TEXT").contains(type), "变量类型无效");
            if (has(variable, "source")) {
                check(FieldType.valueOf(type) == business.conditionFields().get(variable.path("source").asText()), "变量来源与类型不匹配");
            }
            if ("NUMBER".equals(type) && has(variable, "defaultValue")) {
                number(variable.path("defaultValue").asText());
            }
            fields.put(key, FieldType.valueOf(type));
            if ("TEXT".equals(type) && !has(variable, "source")) {
                participantVariables.add(key);
            }
        }
    }

    private void compile(WorkflowBusiness business, Function<String, WorkflowBusiness> providers, boolean released, Set<String> participantNodes) {
        validateStructure(graph);
        // 抄送不要求收件人拥有原单读取权。只允许显式公开的流程变量，不直接读取单据字段、明细或人员标识。
        Set<String> noticeVariables = new HashSet<>();
        for (var variable : graph.path("variables")) {
            if (variable.path("allowNotice").asBoolean()) {
                noticeVariables.add(variable.path("key").asText());
            }
        }
        // 单据和人工办理内容由申请人或办理人填写，不能将自由文本当作人员授权来源。
        for (JsonNode node : graph.path("nodes")) {
            noticeVariables.remove(node.path("participantVariable").asText());
            // 服务结果可能来自业务输入，不能直接提升为审批人或通知接收人。
            participantVariables.remove(node.path("serviceOutput").asText());
            if ("manual".equals(node.path("type").asText())) {
                participantVariables.remove(node.path("output").asText());
            }
        }
        for (JsonNode node : graph.path("nodes")) {
            String key = node.path("id").asText();
            nodes.put(key, node);
            text(node.path("name").asText(), "节点名称", 120);
            String type = node.path("type").asText();
            if ("start".equals(type)) {
                check(start == null, "只允许一个开始节点");
                start = key;
            }
            if ("approval".equals(type) || "manual".equals(type)) {
                check(!node.path("userIds").isEmpty() || !node.path("roleIds").isEmpty() || node.path("leaders").asBoolean() || has(node, "participantVariable")
                        || participantNodes.contains(key), "请设置审批人或办理人");
                check(!"manual".equals(type) || "FIRST".equals(node.path("mode").asText("FIRST")), "人工办理节点由首位办理人完成");
                vote(node, 1, 0, 0);
                for (String notice : List.of("enterMessage", "leaveMessage")) {
                    if (has(node, notice)) {
                        NoticeTemplate.validate(node, notice, noticeVariables);
                    }
                }
            }
            if (has(node, "participantVariable")) {
                check(participantVariables.contains(node.path("participantVariable").asText()), "人员变量必须选择无单据来源、无人工或业务服务写入的文本变量");
            }
            if ("message".equals(type)) {
                NoticeTemplate.validate(node, "message", noticeVariables);
            }
            if ("script".equals(type)) {
                text(node.path("script").asText(), "脚本", 8192);
            }
            if ("service".equals(type) || has(node, "service")) {
                check(Set.of("script", "service").contains(type), "当前节点不能调用业务服务");
                String serviceKey = node.path("service").asText();
                if (released && !serviceKey.contains(":")) {
                    check(!node.has("serviceInputs") && !node.has("serviceOutput") && !node.has("serviceRevision")
                            && business.services().stream().anyMatch(candidate -> candidate.code().equals(serviceKey) && candidate.revision() == null),
                            "原有业务服务已失效");
                } else {
                    services.put(key, ServiceBinding.compile(business, providers, node, fields, businessFields, released));
                }
            } else {
                check(!node.has("serviceInputs") && !node.has("serviceOutput") && !node.has("serviceRevision"), "未选择业务服务，不能配置服务参数");
            }
            validateOutput(node);
        }
        check(start != null, "缺少开始节点");
        for (JsonNode edge : graph.path("edges")) {
            String from = edge.path("source").asText(), to = edge.path("target").asText();
            check(!to.equals(start), "连线不能指向开始节点");
            if (edge.hasNonNull("condition")) {
                check(!edge.path("isDefault").asBoolean(), "缺省线不能配置条件");
                validate(edge.path("condition"), fields, detailFields, 0);
            }
            lines.computeIfAbsent(from, ignored -> new ArrayList<>()).add(edge);
        }
        for (var entry : nodes.entrySet()) {
            var outgoing = lines.getOrDefault(entry.getKey(), List.of());
            check("end".equals(entry.getValue().path("type").asText()) == outgoing.isEmpty(), "请检查节点出线：" + entry.getValue().path("name").asText());
            if (outgoing.size() < 2) {
                continue;
            }
            Set<Integer> priorities = new HashSet<>();
            boolean fallback = false;
            for (JsonNode edge : outgoing) {
                if (edge.path("isDefault").asBoolean()) {
                    check(!fallback, "缺省线重复");
                    fallback = true;
                } else {
                    check(edge.hasNonNull("condition") && edge.path("priority").isInt() && priorities.add(edge.path("priority").asInt()), "分支缺少条件或优先级重复");
                }
            }
            outgoing.sort(Comparator.comparing((JsonNode edge) -> edge.path("isDefault").asBoolean()).thenComparing(Comparator.comparingInt((JsonNode edge) -> edge.path("priority").asInt()).reversed()));
        }
        Set<Visit> visited = new HashSet<>();
        visit(new Visit(start, false, false), visited, new HashSet<>());
        check(visited.stream().map(Visit::node).distinct().count() == nodes.size(), "存在无法到达的节点");
        // 按写入类服务各自搜索可达节点，互斥分支可分别配置同一服务，不枚举全部路径组合。
        services.forEach((id, binding) -> {
            if (binding.service().writes()) {
                String key = nodes.get(id).path("service").asText();
                check(!hasSuccessor(id, next -> key.equals(nodes.get(next).path("service").asText()), new HashSet<>()),
                        "同一条路径不能重复执行同一写入类服务");
            }
        });
    }

    /** 转换入参引用单据 ID 的副本时，只有可达本节点的上游写入会影响其来源。 */
    boolean rewrittenBefore(String id, String variable) {
        var visited = new HashSet<String>();
        for (var entry : nodes.entrySet()) {
            var node = entry.getValue();
            boolean writes = variable.equals(node.path("serviceOutput").asText())
                    || "manual".equals(node.path("type").asText()) && variable.equals(node.path("output").asText());
            if (writes && hasSuccessor(entry.getKey(), id::equals, visited)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasSuccessor(String id, Predicate<String> matches, Set<String> visited) {
        if (!visited.add(id)) {
            return false;
        }
        for (var edge : lines.getOrDefault(id, List.of())) {
            String next = edge.path("target").asText();
            if (matches.test(next) || hasSuccessor(next, matches, visited)) {
                return true;
            }
        }
        return false;
    }

    private void validateOutput(JsonNode node) {
        if (!has(node, "output")) {
            return;
        }
        String output = node.path("output").asText();
        check(fields.containsKey(output) && !businessFields.contains(output), "输出必须指向已声明的可写变量");
        // 请求服务必须返回布尔 true，不能在审批结束后才发现结果无法写入数值变量。
        if ("script".equals(node.path("type").asText()) && has(node, "service")) {
            check(fields.get(output) == FieldType.TEXT, "调用业务服务的脚本只能输出到文本变量");
        }
    }

    // 汇合处区分不同到达路径的审批及服务调用状态，避免一条合规路径掩盖另一条绕过审批的路径。
    private void visit(Visit state, Set<Visit> visited, Set<String> active) {
        String key = state.node();
        check(!active.contains(key), "流程中存在循环");
        if (!visited.add(state)) {
            return;
        }
        active.add(key);
        JsonNode node = nodes.get(key);
        String type = node.path("type").asText();
        boolean approved = state.approved() || type.equals("approval");
        var binding = services.get(key);
        boolean legacyService = has(node, "service") && binding == null;
        if (legacyService || binding != null && binding.service().writes()) {
            check(approved, "写入类业务服务必须位于审批通过后");
        }
        if (state.afterLegacyService()) {
            check(type.equals("end"), "原版写入类服务后必须直接结束");
        }
        if (type.equals("end")) {
            check(approved, "每条成功路线均须经过审批");
        }
        var outgoing = lines.getOrDefault(key, List.of());
        if (legacyService) {
            check(outgoing.size() == 1 && !outgoing.getFirst().hasNonNull("condition"), "业务服务后不能再分支");
            serviceRoutes.put(outgoing.getFirst().path("id").asText(), node.path("service").asText());
        }
        for (JsonNode edge : outgoing) {
            visit(new Visit(edge.path("target").asText(), approved, legacyService), visited, active);
        }
        active.remove(key);
    }

    record WriteNode(String name, WorkflowBusiness.BusinessService service) {
    }

    List<WriteNode> versionedWrites() {
        return services.entrySet().stream().filter(item -> versionedWrite(item.getValue().service()))
                .sorted(Map.Entry.comparingByKey())
                .map(item -> new WriteNode(node(item.getKey()).path("name").asText(), item.getValue().service())).toList();
    }

    private static boolean versionedWrite(WorkflowBusiness.BusinessService service) {
        return service.writes() && service.revision() != null;
    }

    private record WriteVisit(String node, boolean written) {
    }

    /** 静态检查只判断是否存在可下推的完整路线。汇合处区分是否已下推，每个节点最多访问两次。 */
    boolean hasWritePath(Predicate<WorkflowBusiness.BusinessService> allowed) {
        return hasWritePath(new WriteVisit(start, false), allowed, new HashSet<>());
    }

    private boolean hasWritePath(WriteVisit state, Predicate<WorkflowBusiness.BusinessService> allowed, Set<WriteVisit> visited) {
        if (!visited.add(state)) {
            return false;
        }
        var binding = services.get(state.node());
        boolean write = binding != null && versionedWrite(binding.service());
        if (write && !allowed.test(binding.service())) {
            return false;
        }
        if ("end".equals(node(state.node()).path("type").asText())) {
            return state.written();
        }
        for (var edge : lines.getOrDefault(state.node(), List.of())) {
            var next = new WriteVisit(edge.path("target").asText(), state.written() || write);
            if (hasWritePath(next, allowed, visited)) {
                return true;
            }
        }
        return false;
    }

    // 方案条件使用当前单据，流程执行只看发布时的字段。后来新增的同名字段不得覆盖原流程变量。
    Map<String, Object> initialSubmission(WorkflowBusiness current, long businessId, Map<String, ?> values) {
        boolean changed = businessRevision != null && !businessRevision.equals(current.revision());
        // 转换类写入必须在新申请进入审批前核对源、目标定义。同一服务在互斥分支重复配置时只校验一次。
        var checked = new HashSet<String>();
        for (var binding : services.values()) {
            var service = binding.service();
            if (versionedWrite(service) && checked.add(service.key(binding.provider().key()))) {
                check(!changed, "源单据版本已变化，请重新发布转换规则和流程并切换审批方案");
                binding.provider().prepareServiceSubmission(businessId, service);
            }
        }
        if (!changed) {
            return initial(values);
        }
        var columns = current.conditionFields();
        var details = current.detailFields();
        for (String key : businessFields) {
            if (detailFields.containsKey(key)) {
                check(details.containsKey(key) && details.get(key).entrySet().containsAll(detailFields.get(key).entrySet()), "原单据明细类型已变化：" + key);
            } else {
                check(columns.get(key) == fields.get(key), "原单据字段类型已变化：" + key);
            }
        }
        var projected = new LinkedHashMap<String, Object>();
        for (var field : values.entrySet()) {
            String key = field.getKey();
            check(columns.containsKey(key) || details.containsKey(key), "未声明的单据字段：" + key);
            if (businessFields.contains(key)) {
                projected.put(key, field.getValue());
            }
        }
        return initial(projected, details);
    }

    Map<String, Object> initial(Map<String, ?> values) {
        return initial(values, detailFields);
    }

    private Map<String, Object> initial(Map<String, ?> values, Map<String, Map<String, FieldType>> currentDetails) {
        Map<String, Object> inputs = new LinkedHashMap<>();
        // 单据精确小数常以字符串传递，试算、启动和脚本必须得到同一数值类型。
        for (var field : values.entrySet()) {
            String key = field.getKey();
            check(businessFields.contains(key), "未声明的单据字段：" + key);
            if (detailFields.containsKey(key)) {
                continue;
            }
            Object value = field.getValue();
            if (value != null && !(value instanceof String text && text.isBlank())) {
                assign(inputs, key, value);
            }
        }
        for (JsonNode variable : graph.path("variables")) {
            String key = variable.path("key").asText();
            // 使用已按单据字段类型转换的值，空白来源与未填来源一样回落到默认值。
            Object value = inputs.get(variable.path("source").asText());
            if (value == null && has(variable, "defaultValue")) {
                value = variable.path("defaultValue").asText();
            }
            if (value != null) {
                assign(inputs, key, value);
            }
        }
        detailFields.forEach((key, columns) -> {
            var rows = DetailConditions.rows(values.get(key), currentDetails.get(key));
            if (!columns.equals(currentDetails.get(key))) {
                rows.forEach(row -> row.keySet().retainAll(columns.keySet()));
            }
            inputs.put(key, rows);
        });
        return inputs;
    }

    void assign(Map<String, Object> inputs, String key, Object value) {
        check(value != null, "变量值不能为空");
        inputs.put(key, fields.get(key) == FieldType.NUMBER ? number(value) : resultText(value));
    }

    // 试算展示和文本变量保持一致，避免数值型脚本结果 100 写入人员变量时变为 1E+2。
    private static String resultText(Object value) {
        return value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString();
    }

    ServiceBinding service(String id) {
        return services.get(id);
    }

    List<String> externalServiceFeatures(WorkflowBusiness source) {
        return services.values().stream().map(ServiceBinding::provider)
                .filter(provider -> !provider.key().equals(source.key()))
                .map(WorkflowBusiness::featureKey).distinct().sorted().toList();
    }

    /** 仅原版已发布流程在交付时按已走过的连线确定服务。 */
    Map<String, String> serviceRoutes() {
        return Map.copyOf(serviceRoutes);
    }

    String start() {
        return start;
    }

    JsonNode node(String id) {
        return nodes.get(id);
    }

    JsonNode next(String key, Map<String, ?> inputs) {
        for (JsonNode edge : lines.getOrDefault(key, List.of())) {
            if (!edge.hasNonNull("condition") || matches(edge.path("condition"), fields, detailFields, inputs)) {
                return edge;
            }
        }
        throw invalid("节点未命中任何出线，且未配置缺省线");
    }

    static String tryScript(WorkflowBusiness business, String model, String nodeId, Map<String, String> inputs, ScriptRunner runner, Collection<WorkflowBusiness> providers) {
        var preview = new FlowGraph(business, readDraft(model));
        text(nodeId, "试算节点", 100);
        JsonNode selected = null;
        for (JsonNode node : preview.graph.path("nodes")) {
            if (nodeId.equals(node.path("id").asText())) {
                check(selected == null && "script".equals(node.path("type").asText()), "请选择唯一的脚本节点");
                selected = node;
            }
        }
        check(selected != null, "试算节点不存在");
        String script = text(selected.path("script").asText(), "脚本", 8192);
        if (has(selected, "service")) {
            ServiceBinding.compile(business, selectable(providers), selected, preview.fields, preview.businessFields, false);
        }
        preview.validateOutput(selected);
        var values = preview.samples(inputs);
        Object result = runner.preview(script, FlowRules.write(values));
        if (has(selected, "service")) {
            check(Boolean.TRUE.equals(result), "脚本未调用已授权的业务服务");
        }
        if (has(selected, "output")) {
            preview.assign(values, selected.path("output").asText(), result);
        }
        return resultText(result);
    }

    private Map<String, Object> samples(Map<String, String> inputs) {
        check(inputs.keySet().stream().allMatch(key -> fields.containsKey(key) || detailFields.containsKey(key)), "试算只接受已声明的字段和变量");
        var source = new LinkedHashMap<>(inputs);
        source.keySet().retainAll(businessFields);
        Map<String, Object> variables = initial(source);
        for (JsonNode variable : graph.path("variables")) {
            String key = variable.path("key").asText();
            if (inputs.get(key) != null && !inputs.get(key).isBlank()) {
                assign(variables, key, inputs.get(key));
            }
        }
        return variables;
    }

    SimulationVO simulate(Map<String, String> inputs) {
        var variables = samples(inputs);
        List<String> visited = new ArrayList<>(), edges = new ArrayList<>();
        String current = start;
        while (true) {
            visited.add(current);
            if ("end".equals(node(current).path("type").asText())) {
                break;
            }
            JsonNode edge = next(current, variables);
            edges.add(edge.path("id").asText());
            current = edge.path("target").asText();
        }
        var result = new SimulationVO();
        result.setNodeIds(visited);
        result.setEdgeIds(edges);
        return result;
    }
}
