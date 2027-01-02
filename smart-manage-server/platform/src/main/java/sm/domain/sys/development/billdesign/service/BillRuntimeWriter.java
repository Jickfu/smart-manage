package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.LongConsumer;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.formula.contract.FormulaCatalog;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 页面和业务对象契约共用整单写入流程。调用方在当前事务中锁定发布版本并核验操作权限。 */
@Component
@RequiredArgsConstructor
class BillRuntimeWriter {
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final FormulaCatalog functions;
    private final BillReferences references;
    // 监听器可能通过单据网关访问另一张单据，按需解析以避免与写入器形成构造依赖环。
    private final ObjectProvider<BillMutationListener> listeners;

    private enum Mode {
        PREPARE_DRAFT, PREPARE_SAVE, PUSH, SAVE, SUBMIT
    }

    record Prepared(BillSaveForm command, BillReferences.Projection projection, List<String> skipped) {
    }

    Prepared prepareDraft(BillRuntimeReader.Access access, BillSaveForm form) {
        check(form.id() == null && form.version() == null, "只能准备新增的单据草稿");
        return prepare(access, form, Mode.PREPARE_DRAFT);
    }

    /** 导入预检与普通新增共用规则和校验，跳过下推专用的冻结前检查。 */
    Prepared prepareAction(BillRuntimeReader.Access access, BillSaveForm form) {
        check(form.id() != null && form.version() != null, "操作预览只接受已保存的单据");
        return prepare(access, form, Mode.PREPARE_SAVE);
    }

    Prepared prepareSave(BillRuntimeReader.Access access, BillSaveForm form) {
        check(form.id() == null && form.version() == null, "只能预检新增记录");
        return prepare(access, form, Mode.PREPARE_SAVE);
    }

    /** 单据转换只创建目标草稿，不复制源单附件。 */
    BillTableStore.Written draft(BillRuntimeReader.Access access, BillSaveForm form, boolean linked) {
        return write(access, form, linked ? Mode.PUSH : Mode.SAVE, ignored -> {
        });
    }

    BillTableStore.Written write(BillRuntimeReader.Access access, BillSaveForm form, boolean submit, LongConsumer saveAttachments) {
        return write(access, form, submit ? Mode.SUBMIT : Mode.SAVE, saveAttachments);
    }

    private BillTableStore.Written write(BillRuntimeReader.Access access, BillSaveForm form, Mode mode, LongConsumer saveAttachments) {
        boolean submit = mode == Mode.SUBMIT;
        var command = prepare(access, form, mode).command();
        // 逐行写后回调须取得真实行 ID。沿用转换临时键，普通新增行在服务端生成请求内的键。
        boolean rowCallbacks = access.model().plugins().stream().anyMatch(binding -> binding.enabled() && binding.entityId() != null
                && binding.event().equals(submit ? "submit.afterWrite" : "save.afterWrite"));
        if (rowCallbacks) {
            command = identify(command, null);
        }
        var written = tables.saveWithIds(access.model(), access.orgId(), access.userId(), command, submit);
        saveAttachments.accept(written.id());
        if (!access.model().hasMasterData()) {
            // 校验和持久化需要完整单头，反写只能读取操作者可见的值。缺失的反写取值交由关联账本拒绝，整单回滚。
            var mutation = new BillMutation(access.model().objectKey(), written.id(), BillFieldWrites.readable(access, "head", command.values()), written.rowIds(), access.orgId());
            listeners.orderedStream().forEach(listener -> listener.saved(mutation));
        }
        plugins.invoke(access, submit ? "submit.afterWrite" : "save.afterWrite", written.id(), command.values(), false, rowCallbacks ? identify(command, written).entries() : command.entries());
        return written;
    }

    private static BillSaveForm identify(BillSaveForm command, BillTableStore.Written written) {
        var entries = new LinkedHashMap<String, List<BillSaveForm.Row>>();
        command.entries().forEach((key, rows) -> {
            var mapped = new ArrayList<BillSaveForm.Row>();
            for (var row : rows) {
                if (row.id() != null) {
                    mapped.add(row);
                } else if (written == null) {
                    mapped.add(row.temporaryKey() != null ? row : new BillSaveForm.Row(null, row.values(), row.clientKey() != null ? row.clientKey() : "internal:" + mapped.size(), row.clientKey(), row.parentRowId(), row.parentRowKey()));
                } else {
                    var realId = written.temporaryIds().get(key).get(row.temporaryKey());
                    check(realId != null, "未取得分录保存回执");
                    mapped.add(new BillSaveForm.Row(realId, row.values(), null, null, row.parentRowId(), row.parentRowKey()));
                }
            }
            entries.put(key, mapped);
        });
        return command.withData(command.values(), entries);
    }

    List<String> lockedFields(BillRuntimeReader.Access access, long id) {
        if (access.model().hasMasterData()) {
            return List.of();
        }
        return listeners.orderedStream().flatMap(listener -> listener.lockedFields(access.model().objectKey(), id).stream()).distinct().toList();
    }

    private static void verifyFields(BillRuntimeReader.Access access, BillSaveForm command, BillRecordVO previous, List<String> locked) {
        var model = access.model();
        BillDataPolicies.requireOwner(model, access.userId(), command.values(), previous);
        if (locked.isEmpty()) {
            return;
        }
        for (var field : model.entities().getFirst().fields()) {
            if (locked.contains(field.id())) {
                check(BillRowRules.equal(field, previous.values().get(field.key()), command.values().get(field.key())), "下推生成的字段不能修改：" + field.name());
            }
        }
    }

    private Prepared prepare(BillRuntimeReader.Access access, BillSaveForm form, Mode mode) {
        check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开单据");
        boolean submit = mode == Mode.SUBMIT;
        boolean preparing = mode == Mode.PREPARE_DRAFT || mode == Mode.PREPARE_SAVE;
        boolean pushing = mode == Mode.PREPARE_DRAFT || mode == Mode.PUSH;
        String operation = submit ? "submit" : "save";
        var model = access.model();
        if (form.id() != null) {
            tables.requireEditable(model, access.orgId(), access.userId(), form.id(), form.version(), submit);
        } else if (model.dataPolicy() != null) {
            tables.requireCreate(model, access.orgId(), access.userId(), submit);
        }
        var previous = form.id() == null ? null : tables.detail(model, access.orgId(), access.userId(), form.id());
        var input = form;
        form = BillFieldWrites.restore(access, input, previous);
        form = BillValues.prepare(model, form, submit, access.userId(), previous, references);
        var plan = new BillRulePlan(model, functions);
        var context = BillValues.context(model, form, submit, access.userId());
        plan.calculate(model, form, references, previous, context, BillRulePlan.Phase.FORM_INPUT);
        BillFieldWrites.verifyVisibility(access, input, form);
        // 采用创建下推关联时冻结的策略，先检查输入与联动结果，再复核服务插件的最终输出。
        var locked = previous == null ? List.<String>of() : lockedFields(access, previous.id());
        verifyFields(access, form, previous, locked);
        plugins.validate(model);
        var values = new LinkedHashMap<>(form.values());
        var skipped = plugins.invoke(access, operation + ".beforeWrite", form.id(), values, preparing, form.entries());
        if (!skipped.isEmpty()) {
            // 未完成写前加工时，候选字段和依赖这些值的检查均不能声称有效。
            var uncovered = new ArrayList<>(skipped);
            uncovered.add("写前加工未完成，未复核目标字段、引用范围和保存校验插件");
            return new Prepared(null, null, List.copyOf(uncovered));
        }
        // 只重算派生值，不再执行写前插件。任何入口均按最终值检查归属、冻结、必填和引用。
        var command = form.withData(values, form.entries());
        if (model.plugins().stream().anyMatch(binding -> binding.enabled() && binding.event().equals(operation + ".beforeWrite"))) {
            values.putAll(BillValues.sums(model, form.entries()));
            plan.calculate(model, command, references, previous, context, BillRulePlan.Phase.AFTER_PLUGIN);
        }
        plan.verify(command, previous, context, pushing && model.sourceLockedFields() != null ? model.sourceLockedFields() : List.of());
        BillValues.verify(model, command, submit);
        verifyFields(access, command, previous, locked);
        // 下推完成后这些值无法再补录。仅对即将冻结的字段提前核对提交必填，其他字段照常允许暂存。
        if (pushing && model.sourceLockedFields() != null && model.operations().contains("submit")) {
            for (var field : model.entities().getFirst().fields()) {
                if (model.sourceLockedFields().contains(field.id()) && BillFieldChecks.needsValue(field, true)) {
                    check(!BillValues.empty(values.get(field.key())), "下推保护字段“" + field.name() + "”提交时必填，请配置取值或解除保护");
                }
            }
        }
        BillReferences.Projection projection = null;
        if (preparing) {
            projection = references.validateDraft(model, command, access.orgId());
        } else {
            // 基础资料保存后立即生效，不能走单据草稿原值暂存的路径。
            references.validate(model, command, access.orgId(), submit || model.hasMasterData() ? null : previous);
        }
        var unchecked = plugins.invoke(access, operation + ".validate", form.id(), values, preparing, command.entries());
        return new Prepared(command, projection, unchecked);
    }
}
