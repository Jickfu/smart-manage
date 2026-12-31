package sm.domain.sys.development.appworkspace.service;

import java.util.LinkedHashMap;
import java.util.List;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO.Binding;
import sm.domain.sys.development.appworkspace.service.WorkspaceSnapshots.Document;
import sm.domain.sys.development.formula.contract.FormulaCalls;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.domain.sys.development.formula.contract.FormulaDefinition;
import sm.system.exception.BizException;

/** 只检查已授权宿主定义中的函数契约，不执行公式，不返回常量、脚本或用例。 */
@Component
@RequiredArgsConstructor
class WorkspaceFormulaBindings {
    private final FormulaCatalog functions;
    private final JsonMapper json;

    void append(Document document, List<Binding> bindings, int position) {
        if (!StpUtil.hasPermission(WorkspacePermission.FORMULA_CATALOG)) {
            return;
        }
        if ("BILL".equals(document.resource().kind())) {
            for (var rule : document.body().path("rules")) {
                for (var call : FormulaCalls.bindings(rule)) {
                    bindings.add(binding(document, call, ++position, rule.path("id").asString(""), rule.path("enabled").asBoolean(true)));
                }
            }
        } else {
            // 批量查询已投影为函数数组。单个版本对比读取整份规则，按同样规则抽取。
            for (var call : FormulaCalls.bindings(document.body())) {
                bindings.add(binding(document, call, ++position, "formula_" + position, true));
            }
        }
    }

    private Binding binding(Document document, JsonNode call, int position, String id, boolean enabled) {
        String key = call.path("key").asString("");
        String issue = null;
        var params = new LinkedHashMap<String, String>();
        try {
            var formula = call.hasNonNull("formula") ? json.treeToValue(call.get("formula"), FormulaDefinition.class) : null;
            var signature = functions.require(key, formula);
            var arguments = call.path("arguments");
            if (!arguments.isArray() || arguments.size() != signature.parameters().size()) {
                issue = "函数参数数量与登记签名不符";
            } else {
                for (int index = 0; index < arguments.size(); index++) {
                    var value = arguments.get(index);
                    var parameter = signature.parameters().get(index);
                    params.put(parameter.name() + "（" + parameter.key() + "）", value.path("fieldId").asString(value.path("key").asString(value.path("kind").asString(""))));
                }
            }
            if (formula != null) {
                var dependencies = FormulaCalls.keys(call);
                dependencies.remove(key);
                if (!dependencies.isEmpty()) {
                    params.put("依赖函数", String.join("、", dependencies));
                }
            }
        } catch (BizException | JacksonException invalid) {
            issue = "函数未登记、签名不符或依赖快照失效";
        }
        return new Binding(document.resource(), document.version(), key, id, "函数计算", position, enabled, null, params, issue, null);
    }
}
