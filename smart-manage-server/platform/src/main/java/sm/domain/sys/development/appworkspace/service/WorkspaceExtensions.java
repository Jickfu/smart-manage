package sm.domain.sys.development.appworkspace.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO.Activity;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO.Binding;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceExtensionsVO.Extension;
import sm.domain.sys.development.appworkspace.service.WorkspaceSnapshots.Document;
import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billconversion.model.vo.ConversionPluginVO;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.common.PluginActivity;

/** 登记清单和使用位置各有独立授权。诊断不加载实现类或调用插件，也不把设计稿视作已运行版本。 */
@Component
@RequiredArgsConstructor
class WorkspaceExtensions {
    private final BillDesignService bills;
    private final BillConversionService conversions;
    private final WorkspaceAccess access;
    private final WorkspaceFormulaBindings formulas;

    WorkspaceExtensionsVO inspect(List<Document> documents) {
        var catalog = new LinkedHashMap<String, Extension>();
        boolean billCatalog = access.allowed("DESIGN", true) && StpUtil.hasPermission(BillDesignPermission.CATALOG);
        boolean ruleCatalog = access.allowed("RULE", true) && StpUtil.hasPermission(BillConversionPermission.CATALOG);
        if (billCatalog) {
            var design = bills.catalog();
            for (var plugin : design.plugins()) {
                var params = new LinkedHashMap<String, List<String>>();
                for (var param : plugin.parameters()) {
                    params.put(param.key(), param.types());
                }
                String event = plugin.events().getFirst();
                String category = event.startsWith("form.") ? "编辑界面" : event.startsWith("list.") ? "列表界面" : "操作服务";
                catalog.put("BILL:" + plugin.key(), new Extension("BILL", plugin.key(), plugin.name(), category, plugin.provider(), plugin.implementationVersion(), plugin.events(), params, plugin.preparation()));
            }
            for (var handler : design.commands()) {
                var params = new LinkedHashMap<String, List<String>>();
                handler.parameters().forEach(parameter -> params.put(parameter.key(), parameter.types()));
                String version = handler.key().substring(handler.key().lastIndexOf('.') + 1);
                catalog.put("BILL:" + handler.key(), new Extension("BILL", handler.key(), handler.name(), "自定义操作", "JAVA", version, handler.events(), params, handler.preparation()));
            }
        }
        var conversionPlugins = new LinkedHashMap<String, ConversionPluginVO>();
        if (ruleCatalog) {
            for (var plugin : conversions.catalog()) {
                conversionPlugins.put(plugin.key(), plugin);
                var params = new LinkedHashMap<String, List<String>>();
                plugin.parameters().forEach((key, type) -> params.put(key, List.of(type)));
                String version = plugin.key().substring(plugin.key().lastIndexOf('.') + 1);
                catalog.put("RULE:" + plugin.key(), new Extension("RULE", plugin.key(), plugin.name(), "转换扩展", plugin.kind(), version, List.of(plugin.stage()), params, plugin.safe()));
            }
        }

        var releases = new LinkedHashMap<String, Integer>();
        var bindings = new ArrayList<Binding>();
        for (var document : documents) {
            String kind = document.resource().kind();
            if ("FLOW".equals(kind)) {
                scripts(document, bindings);
            } else if ("BILL".equals(kind) || "RULE".equals(kind)) {
                var types = new LinkedHashMap<String, String>();
                for (var field : WorkspaceImpact.fields(document.body())) {
                    types.put(field.path("id").asString(""), field.path("type").asString(""));
                }
                int position = 0;
                for (var item : document.body().path("plugins")) {
                    String key = item.path("key").asString("");
                    var extension = catalog.get(kind + ":" + key);
                    String event = item.path("event").asString(extension == null ? "" : extension.events().getFirst());
                    var params = new LinkedHashMap<String, String>();
                    var fields = item.path("bindings");
                    for (String parameter : fields.propertyNames()) {
                        params.put(parameter, fields.get(parameter).asString(""));
                    }
                    String id = item.path("id").asString(key);
                    boolean bill = "BILL".equals(kind);
                    boolean authorized = bill ? billCatalog : ruleCatalog;
                    String problem = authorized ? diagnostic(extension, event, params, types) : "无权核对部署目录";
                    if (!bill && problem == null) {
                        var plugin = conversionPlugins.get(key);
                        var endpoints = document.ruleFields();
                        var bound = ConversionPlugin.Stage.BEFORE.name().equals(plugin.stage()) ? endpoints.source() : endpoints.target();
                        if (!ConversionPlugin.accepts(plugin.parameters(), plugin.writes(), params, bound)) {
                            problem = "绑定字段缺失、类型不符或目标不可写";
                        }
                    }
                    bindings.add(new Binding(document.resource(), document.version(), key, id, event, ++position, item.path("enabled").asBoolean(false),
                            item.path("triggerId").asString(null), params, problem,
                            authorized ? activity(document, id, bill) : null));
                }
                if ("BILL".equals(kind)) {
                    if (billCatalog && !WorkspaceSnapshots.DRAFT.equals(document.version())) {
                        releases.put(document.resource().number(), Integer.valueOf(document.version()));
                    }
                    for (var item : document.body().path("commands")) {
                        if (!"custom".equals(item.path("operation").asString(""))) {
                            continue;
                        }
                        String key = item.path("handler").asString("");
                        String id = "command:" + item.path("id").asString("");
                        var params = new LinkedHashMap<String, String>();
                        var fields = item.path("bindings");
                        for (String parameter : fields.propertyNames()) {
                            params.put(parameter, fields.get(parameter).asString(""));
                        }
                        String problem = billCatalog ? diagnostic(catalog.get("BILL:" + key), "command.execute", params, types) : "无权核对部署目录";
                        bindings.add(new Binding(document.resource(), document.version(), key, id, "command.execute", ++position, item.path("enabled").asBoolean(false),
                                null, params, problem, billCatalog ? activity(document, id, true) : null));
                        for (var step : item.path("steps")) {
                            String service = step.path("handler").asString("");
                            var parameters = new LinkedHashMap<String, String>();
                            var inputs = step.path("inputs");
                            for (var parameter : inputs.propertyNames()) {
                                var input = inputs.path(parameter);
                                // 固定值只展示来源类型，避免经诊断页暴露业务内容。
                                parameters.put(parameter, input.path("source").asString("固定值"));
                            }
                            var outputs = step.path("outputs");
                            for (var parameter : outputs.propertyNames()) {
                                parameters.put("回填 " + parameter, outputs.path(parameter).asString(""));
                            }
                            String issue = !billCatalog ? "无权核对部署目录" : catalog.containsKey("BILL:" + service) ? null : "未找到对应注册键";
                            bindings.add(new Binding(document.resource(), document.version(), service, id + ":" + step.path("id").asString(""),
                                    "command.service", ++position, item.path("enabled").asBoolean(false), step.path("entityId").asString(null), parameters, issue, null));
                        }
                    }
                }
                formulas.append(document, bindings, position);
            }
        }
        return new WorkspaceExtensionsVO(catalog.values().stream().sorted(Comparator.comparing(Extension::kind).thenComparing(Extension::key)).toList(), bindings, releases.isEmpty() ? List.of() : bills.recentExecutions(releases));
    }

    private Activity activity(Document document, String id, boolean bill) {
        if (WorkspaceSnapshots.DRAFT.equals(document.version())) {
            return null;
        }
        var host = new PluginActivity.Host(bill ? document.resource().number() : document.resource().resourceId(), Integer.parseInt(document.version()));
        var sample = bill ? bills.recentPlugin(host, id) : conversions.recentPlugin(host, id);
        return sample == null ? null : new Activity(sample.time(), sample.micros(), sample.success());
    }

    private static void scripts(Document document, List<Binding> result) {
        int position = 0;
        for (var node : document.body().path("nodes")) {
            position++;
            if ("script".equals(node.path("type").asString(""))) {
                String id = node.path("id").asString("");
                result.add(new Binding(document.resource(), document.version(), id, id, node.path("name").asString("脚本节点"), position, true, null, Map.of(), "由流程管理，不随方案交付", null));
            }
        }
    }

    private static String diagnostic(Extension plugin, String event, Map<String, String> params, Map<String, String> types) {
        if (plugin == null) {
            return "未找到对应注册键";
        }
        if (!plugin.events().contains(event)) {
            return "事件与当前契约不匹配";
        }
        if (!params.keySet().equals(plugin.parameters().keySet())) {
            return "参数清单不匹配";
        }
        if ("BILL".equals(plugin.kind())) {
            for (var param : params.entrySet()) {
                String type = types.get(param.getValue());
                if (type == null || !plugin.parameters().get(param.getKey()).contains(type)) {
                    return "参数 " + param.getKey() + " 的字段缺失或类型不匹配";
                }
            }
        }
        return null;
    }
}
