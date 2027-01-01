package sm.domain.workflow.process.flow.service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import com.fasterxml.jackson.databind.JsonNode;

import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.ServiceContext;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.invalid;
import static sm.domain.workflow.process.flow.service.FlowRules.number;
import static sm.domain.workflow.process.flow.service.FlowRules.textProperties;

/** 只从已注册的服务声明编译参数。模型不能指定实现类、方法、身份或改写参数类型。 */
record ServiceBinding(WorkflowBusiness provider, BusinessService service, JsonNode inputs, String output) {
    static void validateStructure(JsonNode node) {
        textProperties(node, "serviceOutput");
        if (node.has("serviceInputs")) {
            var bindings = node.path("serviceInputs");
            check(bindings.isObject(), "业务服务参数应按名称绑定");
            for (JsonNode binding : bindings) {
                check(binding.isObject() && binding.size() == 1 && (binding.path("value").isTextual() || binding.path("variable").isTextual()),
                        "业务服务参数必须选择固定值、单据字段或流程变量");
            }
        }
    }

    static BusinessService declaration(WorkflowBusiness provider, String key) {
        return BusinessDirectory.validatedServices(provider).stream().filter(candidate -> candidate.key(provider.key()).equals(key))
                .findFirst().orElseThrow(() -> invalid("未注册该业务服务"));
    }

    static ServiceBinding compile(WorkflowBusiness source, Function<String, WorkflowBusiness> providers, JsonNode node, Map<String, FieldType> fields,
            Set<String> businessFields, boolean released) {
        validateStructure(node);
        String key = node.path("service").asText();
        int separator = key.indexOf(':');
        check(separator > 0 && separator == key.lastIndexOf(':') && separator < key.length() - 1, "请重新选择业务服务并配置参数");
        String owner = key.substring(0, separator);
        var provider = providers.apply(owner);
        check(owner.equals(provider.key()), "业务服务所属单据不可用");
        BusinessService service;
        if (node.has("serviceRevision")) {
            var revision = node.path("serviceRevision");
            check(released && revision.isTextual() && !revision.asText().isBlank(), "业务服务版本只能来自流程发布记录");
            service = provider.releasedService(key.substring(separator + 1), revision.asText());
            check(service != null && key.equals(service.key(owner)) && revision.asText().equals(service.revision()), "原业务服务版本已失效");
        } else {
            service = declaration(provider, key);
            check(!released || service.revision() == null, "已发布流程缺少业务服务版本");
        }
        check(!service.privateToDocument() || owner.equals(source.key()), "不能使用其他单据的私有服务");
        var inputs = node.path("serviceInputs");
        String scriptOutput = node.path("output").asText();
        check(inputs.properties().stream().allMatch(entry -> service.inputs().stream().anyMatch(parameter -> parameter.key().equals(entry.getKey()))),
                "业务服务存在未声明的入参");
        for (var parameter : service.inputs()) {
            var binding = inputs.path(parameter.key());
            if (binding.isMissingNode() || binding.has("variable") && binding.path("variable").asText().isBlank()) {
                check(!parameter.required(), "请配置业务服务入参：" + parameter.name());
                continue;
            }
            if (binding.has("variable")) {
                String variable = binding.path("variable").asText();
                // 输入允许直接读取提交时冻结的单头字段。写回仍只接受显式声明的流程变量。
                check(fields.get(variable) == parameter.type(), "请选择同类型的单据字段或流程变量：" + parameter.name());
                check(!variable.equals(scriptOutput), "同一节点的脚本输出不能作为业务服务入参");
            } else {
                String value = binding.path("value").asText();
                check(!parameter.required() || !value.isBlank(), "请填写业务服务入参：" + parameter.name());
                if (!value.isBlank() && parameter.type() == FieldType.NUMBER) {
                    number(value);
                }
            }
        }
        String output = node.path("serviceOutput").asText("");
        if (service.output() == null) {
            check(output.isEmpty(), "该业务服务没有返回值");
        } else {
            check(fields.get(output) == service.output().type() && !businessFields.contains(output), "请选择同类型的流程变量接收服务结果");
            check(!output.equals(scriptOutput), "脚本和业务服务不能写入同一输出变量");
        }
        return new ServiceBinding(provider, service, inputs, output);
    }

    Object execute(ServiceContext context, Map<String, Object> variables) {
        var arguments = new LinkedHashMap<String, Object>();
        for (var parameter : service.inputs()) {
            var binding = inputs.path(parameter.key());
            Object value = binding.has("variable") ? variables.get(binding.path("variable").asText()) : binding.path("value").asText(null);
            if (value == null || value instanceof String content && content.isBlank()) {
                check(!parameter.required(), "业务服务入参未赋值：" + parameter.name());
                continue;
            }
            arguments.put(parameter.key(), parameter.type() == FieldType.NUMBER ? number(value) : value.toString());
        }
        Object result = service.revision() == null
                ? provider.executeService(context, service.code(), Map.copyOf(arguments))
                : provider.executeBoundService(context, service, Map.copyOf(arguments));
        if (service.output() != null) {
            check(service.output().type() == FieldType.NUMBER ? result instanceof Number : result instanceof String, "业务服务返回值类型不符");
        }
        return result;
    }
}
