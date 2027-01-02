package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billconversion.contract.ConversionPlugin.Stage;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Plugin;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionPluginVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.common.PluginActivity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

@Component
class ConversionPlugins {
    final PluginActivity activity = new PluginActivity();
    private final Map<String, ConversionPlugin> installed;

    ConversionPlugins(List<ConversionPlugin> plugins) {
        for (var plugin : plugins) {
            if ((plugin.definition().stage() == Stage.AFTER_LINK) != (plugin instanceof ConversionPlugin.AfterLink)) {
                throw new IllegalArgumentException("转换写后事件与实现不匹配：" + plugin.definition().key());
            }
        }
        installed = plugins.stream().collect(Collectors.toUnmodifiableMap(item -> item.definition().key(), Function.identity()));
    }

    List<ConversionPluginVO> catalog() {
        return installed.values().stream().map(item -> {
            var spec = item.definition();
            return new ConversionPluginVO(spec.key(), spec.name(), spec.stage().name(), item.kind(), spec.safe(), spec.parameters(), spec.writes().stream().sorted().toList());
        }).sorted(Comparator.comparing(ConversionPluginVO::key)).toList();
    }

    void validate(ConversionSnapshot snapshot, List<ConversionIssueVO> issues) {
        var keys = new HashSet<String>();
        for (var binding : snapshot.rule().plugins()) {
            var item = installed.get(binding.key());
            if (!keys.add(binding.key()) || item == null) {
                issues.add(new ConversionIssueVO("plugin", binding.key(), null, "转换插件不存在、版本已失效或重复登记"));
                continue;
            }
            var spec = item.definition();
            var object = spec.stage() == Stage.BEFORE ? snapshot.source() : snapshot.target();
            var fields = object.fields().stream().map(field -> new ConversionPlugin.Field(field.id(), field.type(), field.target() != null, field.writable())).toList();
            if (!ConversionPlugin.accepts(spec.parameters(), spec.writes(), binding.bindings(), fields)) {
                issues.add(new ConversionIssueVO("plugin", binding.key(), null, spec.name() + "的绑定缺失、类型不符或目标不可写"));
            }
        }
    }

    List<String> skipped(ConversionSnapshot snapshot) {
        return snapshot.rule().plugins().stream().filter(Plugin::enabled).map(binding -> installed.get(binding.key()).definition())
                .filter(spec -> spec.stage() != Stage.AFTER_LINK && !spec.safe()).map(spec -> spec.name() + "未开放试算").toList();
    }

    /** 写后事件不影响候选值，保留映射与写前校验结果，同时明确未执行项。 */
    BillPreparation reportSkipped(ConversionSnapshot snapshot, BillPreparation prepared) {
        var skipped = new ArrayList<>(prepared.skipped());
        for (var binding : snapshot.rule().plugins()) {
            var plugin = installed.get(binding.key());
            if (binding.enabled() && plugin instanceof ConversionPlugin.AfterLink) {
                skipped.add(plugin.definition().name() + "（目标及关联写入后，试算不执行）");
            }
        }
        return new BillPreparation(prepared.head(), prepared.entries(), skipped);
    }

    record Invocation(PluginActivity.Host host, List<BillOperationLog.Sample> samples) {
    }

    void linked(ConversionSnapshot snapshot, Map<String, Object> values, ConversionPlugin.Receipt receipt, BillOperationLog.Recorder trace) {
        for (var binding : snapshot.rule().plugins()) {
            if (!binding.enabled() || !(installed.get(binding.key()) instanceof ConversionPlugin.AfterLink plugin)) {
                continue;
            }
            var arguments = arguments(binding, snapshot.target(), values);
            boolean success = false;
            long start = System.nanoTime();
            try {
                plugin.linked(receipt, arguments);
                success = true;
            } finally {
                long elapsed = System.nanoTime() - start;
                activity.record(new PluginActivity.Host(Long.toString(receipt.ruleId()), receipt.version()), binding.key(), elapsed, success);
                trace.phase(new BillOperationLog.Sample("conversion.linked", binding.key(), "linked", elapsed, success));
            }
        }
    }

    private static Map<String, Object> arguments(Plugin binding, BillDescriptor object, Map<String, Object> values) {
        Map<String, Object> arguments = new LinkedHashMap<>();
        binding.bindings().forEach((parameter, id) -> arguments.put(parameter, values.get(field(object, id).key())));
        return Collections.unmodifiableMap(arguments);
    }

    void before(ConversionSnapshot snapshot, Map<String, Object> values, Invocation host) {
        invoke(snapshot, Stage.BEFORE, snapshot.source(), values, List.of(), host);
    }

    BillDraft after(ConversionSnapshot snapshot, BillDraft draft, List<ConversionTraceVO> traces, Invocation host) {
        var values = new LinkedHashMap<>(draft.values());
        invoke(snapshot, Stage.AFTER, snapshot.target(), values, traces, host);
        return new BillDraft(draft.expectedOrgId(), draft.bizDate(), values, draft.entries());
    }

    private void invoke(ConversionSnapshot snapshot, Stage stage, BillDescriptor object, Map<String, Object> values, List<ConversionTraceVO> traces, Invocation host) {
        for (var binding : snapshot.rule().plugins()) {
            var item = installed.get(binding.key());
            var spec = item.definition();
            if (!binding.enabled() || spec.stage() != stage) {
                continue;
            }
            // 试算调用前整组检查 safe，正式下推允许使用未开放试算的已登记插件。
            var arguments = arguments(binding, object, values);
            boolean success = false;
            long start = System.nanoTime();
            try {
                var changes = item.apply(arguments);
                check(changes != null && spec.writes().containsAll(changes.keySet()), "插件返回了未声明的写入项");
                changes.forEach((parameter, value) -> {
                    var target = field(object, binding.bindings().get(parameter));
                    if (value != null) {
                        ConversionType.of(target).validate(value);
                    }
                    Object result = value instanceof List<?> many ? List.copyOf(many) : value;
                    values.put(target.key(), result);
                    traces.add(new ConversionTraceVO("head", target.id(), null, List.of(), spec.name(), result));
                });
                success = true;
            } catch (BizException exception) {
                if (exception.getCode() != ResultEnum.PARAM_ERROR.getCode()) {
                    throw exception;
                }
                throw new PluginFailure(new ConversionIssueVO("plugin", spec.key(), null, spec.name() + "，" + exception.getMsg()), exception);
            } finally {
                if (host != null) {
                    long elapsed = System.nanoTime() - start;
                    activity.record(host.host(), spec.key(), elapsed, success);
                    host.samples().add(new BillOperationLog.Sample("conversion." + stage.name(), spec.key(), stage.name(), elapsed, success));
                }
            }
        }
    }

    private static BillDescriptor.Field field(BillDescriptor object, String id) {
        return object.fields().stream().filter(field -> field.id().equals(id)).findFirst().orElseThrow();
    }

    static class PluginFailure extends RuntimeException {
        private final ConversionIssueVO issue;
        PluginFailure(ConversionIssueVO issue, BizException cause) {
            super(cause);
            this.issue = issue;
        }

        ConversionIssueVO issue() {
            return issue;
        }
    }
}
