package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceReadinessForm.Scenario;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Choice;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Item;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceReadinessVO.Task;
import sm.domain.sys.development.billconversion.service.ConversionReadinessService;
import sm.domain.sys.development.billconversion.service.ConversionReadinessService.Quantity;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.service.BillReadinessService;
import sm.domain.sys.development.billdesign.service.BillReadinessService.ObjectInfo;
import sm.domain.sys.development.report.contract.LineReport;
import sm.system.exception.BizException;

/** 手工下推按当前规则核对，计量报表按发布的计量绑定核对。审批仍走冻结的自动节点。 */
@Component
@RequiredArgsConstructor
class WorkspaceConversionReadiness {
    private final ConversionReadinessService rules;
    private final BillReadinessService bills;
    private final UserDataScopeReader scopes;
    private final WorkspaceAccess access;

    boolean visible() {
        return access.allowed("RULE", true) && access.allowed("CODE", true);
    }

    List<Task> choices(String application) {
        return visible()
                ? rules.rules(application).stream()
                        .map(item -> new Task("MANUAL", item.source(), item.number(), item.name(), item.version())).toList()
                : List.of();
    }

    void manual(Task task, ReadinessSubject subject, List<Item> items, Consumer<ReadinessCheck> menu,
            BiConsumer<ReadinessCheck, ObjectInfo> create) {
        var rule = new ReadinessCheck(new Choice(task.key(), task.name(), null), items).at("转换规则", task.version());
        try {
            var plan = rules.inspect(task.source(), task.key(), true);
            for (var issue : plan.issues()) {
                String position = issue.scope() == null ? "转换规则" : issue.scope();
                rule.at(issue.fieldId() == null ? position : position + " / " + issue.fieldId(), task.version())
                        .bind("issue:" + position + ":" + (issue.fieldId() == null ? "" : issue.fieldId())).block("规则编译", issue.message(), "RULE");
            }
            if (plan.issues().isEmpty()) {
                rule.pass("手工下推", plan.source().name() + " 第 " + plan.source().version() + " 版 → " + plan.target().name()
                        + " 第 " + plan.target().version() + " 版，结构、分组、扩展及草稿能力匹配", "RULE");
            }
            var source = endpoint(plan.source(), items, "下推来源");
            var target = endpoint(plan.target(), items, "创建目标草稿");
            menu.accept(source);
            source.permissions("来源授权", subject, plan.writeback() ? List.of("listPage", "detail", "save") : List.of("listPage", "detail"));
            scope(plan.source(), source, subject, true, plan.writeback());
            if ("CODE".equals(plan.target().definitionSource())) {
                target.permissions("目标授权", subject, List.of("listPage", "detail", "save"));
                target.review("代码提供方", "目标草稿的创建范围和必填值由提供方按实际输入核实", "RESOURCES");
            } else {
                create.accept(target, bills.inspect(plan.target().objectKey()));
            }
            var writable = fields(plan.target(), subject);
            var readable = fields(plan.source(), subject);
            for (var id : plan.head()) {
                group(rule, "单头分组", id, writable);
            }
            for (var id : plan.lines()) {
                group(rule, "分录合行", id, writable);
            }
            for (var id : plan.parameters()) {
                group(rule, "分配参数", id, writable);
            }
            for (var quantity : plan.quantities()) {
                var position = rule.at(quantity.entry() + " / " + quantity.field() + " → " + quantity.targetEntry() + " / " + quantity.targetField(), task.version())
                        .bind("issue:" + quantity.targetEntry() + ":" + quantity.targetField());
                if (!readable.readable(quantity.field()) || !writable.writable(quantity.targetField())) {
                    position.block("数量分配", "源数量不可读或目标数量不可写，请核对两端的字段权限", "RULE");
                } else {
                    position.pass("数量分配", "来源与目标的数量绑定可用", "RULE");
                }
            }
            rule.review("实际下推", "需由业务岗位核对单据状态、固定资料、参数、剩余数量、并发占用和插件运行结果", "RULE");
        } catch (BizException failure) {
            rule.block("手工下推", failure.getMsg(), "RULE");
        }
    }

    private static void group(ReadinessCheck rule, String kind, String id, BillFieldAccess fields) {
        var position = rule.at(kind + " / " + id, rule.version()).bind("issue:grouping:" + id);
        if (fields.writable(id)) {
            position.pass(kind, "已绑定目标字段 " + id, "RULE");
        } else {
            position.block(kind, "目标字段不可写，请核对字段权限", "RULE");
        }
    }

    void measurement(ReadinessCheck report, String sourceKey, LineReport lines, ReadinessSubject subject) {
        if (!visible()) {
            report.review("下游计量", "需有权人员核对转换规则、数量字段和下游读取范围", "NONE");
            return;
        }
        try {
            var plan = rules.inspect(sourceKey, lines.ruleNumber(), false);
            var target = plan.target();
            var downstream = endpoint(target, report.items(), "下游计量");
            var quantities = plan.quantities().stream().filter(item -> item.entry().equals(lines.measuredEntryId()) && item.field().equals(lines.measureFieldId())).toList();
            if (quantities.isEmpty() || !target.operations().contains(BillDescriptor.Operation.READ)) {
                report.block("下游计量", "计量绑定已失效或下游提供方未开放读取", "REPORT");
                return;
            }
            // 运行链会对源单和下游同时执行整单联查，仅读取普通报表时不额外要求详情权限。
            endpoint(plan.source(), report.items(), "来源计量").permissions("来源联查", subject, List.of("listPage", "detail"));
            downstream.permissions("下游联查", subject, List.of("listPage", "detail"));
            scope(target, downstream, subject, false, false);
            var fields = fields(target, subject);
            for (var quantity : quantities) {
                var check = downstream.at(quantity.targetEntry() + " / " + quantity.targetField(), target.version());
                if (!available(target, quantity)) {
                    check.block("下游计量", "下游数量列已移除或类型不匹配", "RESOURCES");
                } else if (!fields.readable(quantity.targetField())) {
                    check.block("下游计量", "数量或其依赖字段不可读，报表 " + report.object().name() + " 无法完整统计", "FIELD");
                } else {
                    check.pass("下游计量", "已核对 " + lines.ruleNumber() + " 的下游数量绑定", "RESOURCES");
                }
            }
            report.review("历史关联", "需按实际记录核对全部关联目标及历史数量列的可读性，缺失时不能按零统计", "REPORT");
        } catch (BizException failure) {
            report.block("下游计量", failure.getMsg(), "REPORT");
        }
    }

    private static boolean available(BillDescriptor target, Quantity quantity) {
        return target.entries().stream().filter(entry -> entry.id().equals(quantity.targetEntry())).flatMap(entry -> entry.fields().stream())
                .anyMatch(field -> field.id().equals(quantity.targetField()) && ("INTEGER".equals(field.type()) || "DECIMAL".equals(field.type())));
    }

    private static ReadinessCheck endpoint(BillDescriptor descriptor, List<Item> items, String path) {
        return new ReadinessCheck(new Choice(descriptor.objectKey(), descriptor.name(), null), items).at(path, descriptor.version());
    }

    private BillFieldAccess fields(BillDescriptor descriptor, ReadinessSubject subject) {
        return subject == null || !subject.active() || subject.admin() || "CODE".equals(descriptor.definitionSource())
                ? BillFieldAccess.UNRESTRICTED
                : bills.fields(descriptor.objectKey(), subject.orgId(), subject.userId());
    }

    private void scope(BillDescriptor descriptor, ReadinessCheck check, ReadinessSubject subject, boolean manual, boolean writeback) {
        if ("CODE".equals(descriptor.definitionSource())) {
            check.review("代码提供方", "已核对读取能力，实际可见记录和归属由提供方按业务身份核对", "RESOURCES");
            return;
        }
        var info = bills.inspect(descriptor.objectKey());
        if (subject != null && subject.active()) {
            check.checkScope(scopes, info.policy(), subject, "read", manual ? Scenario.MANUAL : Scenario.READ);
            if (writeback) {
                check.checkScope(scopes, info.policy(), subject, "save", Scenario.EDIT);
            }
        }
    }
}
