package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillActionHandler;
import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billdesign.contract.BillListPlugin;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.contract.BillScriptFactory;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Binding;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO.Parameter;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO.Plugin;
import sm.domain.sys.development.common.PluginActivity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只按已部署的注册键解析。清单顺序来自版本快照，不依赖 Spring 扫描顺序。 */
@Component
@Slf4j
class BillPlugins {
    final PluginActivity activity = new PluginActivity();
    private final Map<String, BillOperationPlugin> services;
    private final List<Plugin> catalog;
    final BillActions commands;

    private static final Set<String> SERVICE_EVENTS = Set.of("save.beforeWrite", "submit.beforeWrite", "save.validate", "submit.validate", "save.afterWrite", "submit.afterWrite", "delete.validate", "delete.afterWrite");
    static final Set<String> STATE_EVENTS = Set.of("enable.validate", "enable.afterWrite", "disable.validate", "disable.afterWrite");

    BillPlugins(List<BillOperationPlugin> providers, List<BillFormPlugin> forms, List<BillListPlugin> lists) {
        this(providers, forms, lists, List.of());
    }

    @Autowired
    BillPlugins(ObjectProvider<BillOperationPlugin> providers, ObjectProvider<BillFormPlugin> forms, ObjectProvider<BillListPlugin> lists, ObjectProvider<BillActionHandler> handlers) {
        this(providers.orderedStream().toList(), forms.orderedStream().toList(), lists.orderedStream().toList(), handlers.orderedStream().toList());
    }

    private BillPlugins(List<BillOperationPlugin> providers, List<BillFormPlugin> forms, List<BillListPlugin> lists, List<BillActionHandler> handlers) {
        commands = new BillActions(handlers);
        services = providers.stream().collect(Collectors.toUnmodifiableMap(BillOperationPlugin::key, Function.identity()));
        var entries = new ArrayList<Plugin>();
        var copy = List.of(new Parameter("source", "来源字段", BillChecks.TYPES), new Parameter("target", "目标字段", BillChecks.TYPES));
        entries.add(new Plugin("copyEmpty", "空值时带出字段", List.of("form.change", "form.init"), copy));
        entries.add(new Plugin("copyValue", "赋值给目标字段", List.of("form.change"), copy));
        entries.add(new Plugin("clearValue", "清空目标字段", List.of("form.change"), List.of(copy.getLast())));
        entries.add(new Plugin("trimKeyword", "去除搜索词首尾空格", List.of("list.beforeQuery"), List.of()));
        var required = List.of(new Parameter("source", "检查字段", BillChecks.TYPES));
        entries.add(new Plugin("requireValue", "所选行字段有值时放行", List.of("list.beforeOpen", "list.buttonClick", "list.beforeOperation"), required));
        entries.add(new Plugin("requireFormValue", "字段有值时放行", List.of("form.beforeReference", "form.beforeUpload", "form.beforeRemoveAttachment",
                "form.beforeCopyRow", "form.beforeDeleteRow", "form.beforeMoveRow", "form.buttonClick", "form.beforeOperation"), required));
        for (var form : forms) {
            if (form.events().isEmpty() || !form.events().stream().allMatch(BillUiEvents::form)) {
                throw new IllegalArgumentException("编辑界面插件事件不合法：" + form.key());
            }
            entries.add(declaration(form.key(), form.name(), form.events(), form.parameters()));
        }
        for (var list : lists) {
            if (list.events().isEmpty() || !list.events().stream().allMatch(BillUiEvents::list)) {
                throw new IllegalArgumentException("列表界面插件事件不合法：" + list.key());
            }
            entries.add(declaration(list.key(), list.name(), list.events(), list.parameters()));
        }
        for (var provider : providers) {
            if (provider.events().isEmpty() || provider.events().stream().anyMatch(event -> !SERVICE_EVENTS.contains(event) && !STATE_EVENTS.contains(event))) {
                throw new IllegalArgumentException("服务插件事件不合法：" + provider.key());
            }
            var declared = declaration(provider.key(), provider.name(), provider.events(), provider.parameters());
            entries.add(new Plugin(declared.key(), declared.name(), declared.events(), declared.parameters(),
                    provider instanceof BillScriptFactory.Program ? "SCRIPT" : "JAVA", provider.implementationVersion(), provider.supportsPreparation()));
        }
        if (entries.stream().map(Plugin::key).distinct().count() != entries.size()
                || commands.catalog().stream().anyMatch(command -> entries.stream().anyMatch(entry -> command.key().equals(entry.key())))) {
            throw new IllegalArgumentException("各类插件的注册键不得重复");
        }
        catalog = List.copyOf(entries);
    }

    private static Plugin declaration(String key, String name, List<String> events, List<BillOperationPlugin.Parameter> parameters) {
        if (!BillChecks.safeKey(key) || key.isBlank() || name == null || name.isBlank()
                || parameters.stream().map(BillOperationPlugin.Parameter::key).distinct().count() != parameters.size()
                || parameters.stream().anyMatch(parameter -> !BillChecks.safeKey(parameter.key()) || parameter.key().isBlank() || parameter.types().isEmpty() || !BillChecks.TYPES.containsAll(parameter.types()))) {
            throw new IllegalArgumentException("插件键、名称或参数不合法：" + key);
        }
        return new Plugin(key, name, List.copyOf(events), parameters.stream()
                .map(item -> new Parameter(item.key(), item.name(), List.copyOf(item.types()))).toList());
    }

    List<Plugin> catalog() {
        return catalog;
    }

    void validate(BillDefinitionForm definition) {
        commands.validate(definition);
        var fields = fields(definition);
        for (var binding : definition.plugins()) {
            Plugin descriptor = catalog.stream().filter(item -> item.key().equals(binding.key())).findFirst().orElse(null);
            check(descriptor != null && descriptor.events().contains(binding.event()), "插件或事件不可用：" + binding.key());
            check(binding.event().startsWith("form.") || binding.event().startsWith("list.") || definition.operations().contains(binding.event().split("\\.")[0]), "请先启用对应操作");
            check(binding.bindings().size() == descriptor.parameters().size(), "请完整配置插件参数");
            for (var parameter : descriptor.parameters()) {
                Field field = fields.get(binding.bindings().get(parameter.key()));
                if (binding.event().startsWith("list.") && field != null) {
                    boolean listed = definition.listView() == null ? definition.listFields().contains(field.id()) : definition.listView().columns().stream().anyMatch(column -> field.id().equals(column.path()));
                    check(listed, "请先将“" + field.name() + "”加入列表，再绑定列表界面插件");
                }
                check(field != null && parameter.types().contains(field.type()), descriptor.name() + "的“" + parameter.name() + "”字段类型不匹配");
            }
            if (Set.of("copyValue", "copyEmpty", "clearValue").contains(binding.key())) {
                Field target = fields.get(binding.bindings().get("target"));
                check(BillFieldChecks.acceptsDraftValue(target) && !BillRulePlan.calculated(definition, target.id()), "不能回填隐藏、只读、合计或计算字段：" + target.name());
                check(!target.id().equals(binding.triggerId()), "触发字段不能回填自身");
            }
            if ("clearValue".equals(binding.key())) {
                check(binding.triggerId() != null && !binding.triggerId().equals(binding.bindings().get("target")), "清空目标字段须指定不同的触发字段");
            }
            if (Set.of("copyEmpty", "copyValue").contains(binding.key())) {
                Field source = fields.get(binding.bindings().get("source"));
                Field target = fields.get(binding.bindings().get("target"));
                check(source != target && BillFieldChecks.sameKind(source, target) && java.util.Objects.equals(source.options(), target.options()), "带出字段必须不同且引用类型一致");
            }
        }
    }

    private static Map<String, Field> fields(BillDefinitionForm definition) {
        return definition.entities().stream().flatMap(section -> section.fields().stream()).collect(Collectors.toMap(Field::id, Function.identity()));
    }

    void invoke(BillDefinitionForm definition, int version, String event, Long id, long orgId, long userId, Map<String, Object> values) {
        invoke(definition, version, event, id, orgId, userId, values, false);
    }

    List<String> invoke(BillDefinitionForm definition, int version, String event, Long id, long orgId, long userId, Map<String, Object> values, boolean preparing) {
        return invoke(definition, version, event, id, orgId, userId, values, preparing, Map.of());
    }

    List<String> invoke(BillDefinitionForm definition, int version, String event, Long id, long orgId, long userId, Map<String, Object> values, boolean preparing, Map<String, List<BillSaveForm.Row>> entries) {
        if (definition.plugins().stream().noneMatch(binding -> binding.enabled() && event.equals(binding.event()))) {
            return List.of();
        }
        var skipped = new ArrayList<String>();
        var fields = fields(definition);
        for (var binding : definition.plugins()) {
            if (!binding.enabled() || !event.equals(binding.event())) {
                continue;
            }
            var plugin = services.get(binding.key());
            // 写前插件按绑定顺序修改值。一旦缺失其中一步，后续即使是纯计算也不能再使用不完整的输入。
            if (preparing && (!plugin.supportsPreparation() || !skipped.isEmpty() && event.endsWith(".beforeWrite"))) {
                skipped.add("未执行" + (event.endsWith(".beforeWrite") ? "写前插件" : "保存校验插件") + "“" + plugin.name() + "”（" + binding.id() + "）");
                continue;
            }
            if (binding.entityId() == null) {
                dispatch(definition, version, event, id, orgId, userId, values, preparing, fields, binding, plugin, null);
                continue;
            }
            var entity = definition.entities().stream().filter(item -> binding.entityId().equals(item.id())).findFirst().orElseThrow();
            var rows = entries.get(entity.key());
            check(rows != null, "缺少插件绑定分录：" + entity.name());
            for (int index = 0; index < rows.size(); index++) {
                var item = rows.get(index);
                var row = new BillOperationPlugin.Row(entity.key(), item.id(), index + 1);
                try {
                    dispatch(definition, version, event, id, orgId, userId, item.values(), preparing, fields, binding, plugin, row);
                } catch (BizException failure) {
                    if (failure.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                        throw failure;
                    }
                    throw new BizException(ResultEnum.PARAM_ERROR, entity.name() + "第" + row.position() + "行 / " + plugin.name() + "：" + failure.getMsg());
                }
            }
        }
        return List.copyOf(skipped);
    }

    private void dispatch(BillDefinitionForm definition, int version, String event, Long id, long orgId, long userId, Map<String, Object> values, boolean preparing,
            Map<String, Field> fields, Binding binding, BillOperationPlugin plugin, BillOperationPlugin.Row row) {
        var arguments = new HashMap<String, Object>();
        binding.bindings().forEach((key, field) -> {
            var value = values.get(fields.get(field).key());
            arguments.put(key, value instanceof List<?> items ? List.copyOf(items) : value);
        });
        long start = System.nanoTime();
        boolean succeeded = false;
        try {
            var result = plugin.apply(new BillOperationPlugin.Invocation(definition.objectKey(), version, event, id, orgId, userId, Collections.unmodifiableMap(arguments), row));
            check(result != null && (result.isEmpty() || event.endsWith(".beforeWrite") && binding.bindings().keySet().containsAll(result.keySet())), "插件尝试修改超出绑定范围的字段");
            result.forEach((key, value) -> {
                Field field = fields.get(binding.bindings().get(key));
                check(!BillRulePlan.calculated(definition, field.id()) && (field.rules() == null || field.rules().sumFieldId() == null), "插件不能改写计算字段：" + field.name());
                if (row != null) {
                    check(BillFieldChecks.acceptsDraftValue(field) && (field.rules() == null || field.rules().visibleWhen() == null && field.rules().readOnlyWhen() == null), "插件不能改写受限分录字段：" + field.name());
                }
                // 先阻止错误类型的输出流入下一个插件，整单必填和引用在写前阶段结束后统一核验。
                check(value == null || BillValues.valid(field, value), "插件返回字段类型或长度不正确：" + field.name());
                values.put(field.key(), value instanceof List<?> items ? List.copyOf(items) : value);
            });
            succeeded = true;
        } finally {
            // 这里只记录本次回调，整个操作仍可能被后续插件回滚。不记录参数、返回值及异常正文。
            long elapsed = System.nanoTime() - start;
            if (!preparing) {
                activity.record(new PluginActivity.Host(definition.objectKey(), version), binding.id(), elapsed, succeeded);
            }
            log.info("单据插件调用 对象={} 发布版本={} 事件={} 绑定={} 成功={} 耗时微秒={}", definition.objectKey(), version, event, binding.id(), succeeded, elapsed / 1000);
        }
    }
}
