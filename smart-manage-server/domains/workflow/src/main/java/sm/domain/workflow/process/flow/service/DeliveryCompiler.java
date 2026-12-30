package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowDelivery.Candidate;
import sm.system.workflow.WorkflowDelivery.Preview;
import sm.system.workflow.WorkflowInstallation.Baseline;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;
import static sm.domain.workflow.process.flow.service.FlowRules.read;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

/** 预检和目标审核共用同一套包身份、服务契约和流程编译器，区别仅在于如何解析参与人。 */
@Component
@RequiredArgsConstructor
class DeliveryCompiler {
    private final DeliveryBaseline local;
    private final BusinessDirectory businesses;
    private final FeaturePathReader features;

    record Input(String code, String name, Baseline baseline, Candidate candidate, ObjectNode model, JsonNode services, List<String> details, List<String> issues) {
        String business() {
            return candidate.business().key();
        }
    }

    record Signature(String service, boolean writes, boolean privateToDocument, List<Parameter> inputs, Parameter output, Integer ruleVersion) {
    }

    Input parse(String code, String name, int version, String definition, Map<String, Candidate> candidates, Baseline baseline) {
        var body = read(definition);
        DeliveryModel.fields(body, Set.of("code", "name", "version", "business", "businessVersion", "model", "services"), "流程定义");
        check(code.equals(body.path("code").textValue()) && name.equals(body.path("name").textValue())
                && body.path("version").isInt() && version == body.path("version").intValue(), "流程正文与清单身份或版本不一致");
        String business = body.path("business").textValue();
        check(business != null && candidates.containsKey(business), "缺少流程绑定的审批单据");
        Candidate source = candidates.get(business);
        check(source.business().key().equals(business) && body.path("businessVersion").isInt()
                && body.path("businessVersion").intValue() == source.sourceVersion(), "流程来源单据版本与包内单据不一致");
        check(body.path("model").isObject() && body.path("services").isObject(), "流程图或服务依赖格式无效");
        var model = (ObjectNode) body.path("model");
        var details = new ArrayList<String>();
        var issues = new ArrayList<String>();
        details.add("审批单据 " + business + " · 来源版本 " + source.sourceVersion() + " · 目标候选版本 " + source.business().revision());
        DeliveryModel.validate(model, identifiers(source, model), details);
        return new Input(code, name, baseline, source, model, body.path("services"), details, issues);
    }

    record Checked(Preview preview, FlowGraph graph, DeliveryBaseline.Current current) {
    }

    Checked validate(Input input, Set<String> declared) {
        var issues = input.issues();
        var details = input.details();
        var business = input.business();
        var code = input.code();
        Compiled actual = null;
        try {
            actual = compile(input.candidate(), input.model(), null, declared, details);
            if (!input.services().equals(read(write(actual.services())))) {
                issues.add("业务服务依赖与所选流程、包内规则或目标服务契约不一致");
            }
        } catch (BizException error) {
            issues.add(error.getMsg());
        }
        var current = local.current(code);
        current.verify(business, input.baseline(), issues);
        return new Checked(new Preview(business, current.version(), details, issues), actual == null ? null : actual.graph(), current);
    }

    static Set<String> identifiers(Candidate source, ObjectNode model) {
        var identifiers = new HashSet<>(source.referenceFields());
        for (var node : model.path("nodes")) {
            String key = node.path("service").asText();
            if (has(node, "serviceOutput") && key.startsWith(source.business().key() + ":") && source.ruleVersions().containsKey(key.substring(key.indexOf(':') + 1))) {
                identifiers.add(node.path("serviceOutput").asText());
            }
        }
        return identifiers;
    }

    record Compiled(FlowGraph graph, Map<String, Signature> services) {
    }

    Compiled compile(Candidate source, ObjectNode model, Map<String, String> frozen, Set<String> declared, List<String> details) {
        // 使用单据参与方的候选业务及服务。外部公开服务仍从真实目录解析并核验可见性。
        WorkflowBusiness business = source.business();
        var graph = FlowGraph.forDelivery(business, write(model), businesses::require, declared);
        var external = Set.copyOf(graph.externalServiceFeatures(business));
        check(external.isEmpty() || features.findVisiblePaths(external).size() == external.size(), "外部业务服务所属功能不可见");
        var signatures = new LinkedHashMap<String, Signature>();
        for (var node : model.path("nodes")) {
            String id = node.path("id").asText();
            String location = "节点 " + node.path("name").asText() + "（" + id + "）";
            if (details != null && node.path("leaders").asBoolean()) {
                details.add(location + " · 组织负责人按运行时任职解析");
            }
            var binding = graph.service(id);
            if (binding == null) {
                continue;
            }
            BusinessService service = binding.service();
            String key = service.key(binding.provider().key());
            Integer version = null;
            if (service.revision() != null) {
                version = source.ruleVersions().get(service.code());
                check(business.key().equals(binding.provider().key()) && version != null, location + " 缺少包内转换规则 " + key);
                check(frozen == null || Integer.toString(version).equals(frozen.get(id)), location + " 冻结的转换规则与所选版本不一致，请重新发布流程");
                // 转换服务只能处理本轮的原单。变量即使是文本，也不能将一个来源库的固定 ID 间接带到目标。
                for (JsonNode input : binding.inputs()) {
                    String variable = input.path("variable").asText();
                    if ("billId".equals(variable)) {
                        continue;
                    }
                    check(model.path("variables").valueStream().anyMatch(item -> variable.equals(item.path("key").asText()) && "billId".equals(item.path("source").asText())),
                            location + " 转换服务只接受源单的单据 ID，不能传入固定单据 ID 或其他来源");
                    check(!graph.rewrittenBefore(id, variable), location + " 转换服务的单据 ID 变量 " + variable + " 可能被前置节点改写，请改用 billId");
                }
            } else {
                check(frozen == null || !frozen.containsKey(id), location + " 的版本化业务服务已发生变化");
            }
            signatures.put(id, new Signature(key, service.writes(), service.privateToDocument(), service.inputs(), service.output(), version));
            if (details != null) {
                details.add(location + " · " + service.name() + "（" + key + "）" + (version == null ? "" : " · 来源规则版本 " + version + " · 目标候选版本 " + service.revision()));
                for (var input : binding.inputs().properties()) {
                    var parameter = input.getValue();
                    details.add(location + " · 入参 " + input.getKey() + " ← " + (parameter.has("value") ? "固定值" : parameter.path("variable").asText()));
                }
                if (service.output() != null) {
                    details.add(location + " · 出参 " + service.output().key() + " → " + binding.output());
                }
            }
        }
        return new Compiled(graph, signatures);
    }

}
