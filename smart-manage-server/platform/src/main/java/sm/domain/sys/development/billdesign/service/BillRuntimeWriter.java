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

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 页面和业务对象契约共用整单写入流程。调用方在当前事务中锁定发布版本并核验操作权限。 */
@Component
@RequiredArgsConstructor
class BillRuntimeWriter {
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final BillReferences references;
    // 监听器可能通过单据网关访问另一张单据，按需解析以避免与写入器形成构造依赖环。
    private final ObjectProvider<BillMutationListener> listeners;

    private enum Mode {
        PREPARE_DRAFT, PUSH, SAVE, SUBMIT
    }

    record Prepared(BillSaveForm command, BillReferences.Projection projection, List<String> skipped) {
    }

    Prepared prepareDraft(BillRuntimeReader.Access access, BillSaveForm form) {
        check(form.id() == null && form.version() == null, "只能准备新增的单据草稿");
        return prepare(access, form, Mode.PREPARE_DRAFT);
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
        var written = tables.saveWithIds(access.model(), access.orgId(), access.userId(), command, submit);
        saveAttachments.accept(written.id());
        if (!access.model().hasMasterData()) {
            // 单据上下游关系只适用于业务单据，资料保存不触发单据反写。
            var mutation = new BillMutation(access.model().objectKey(), written.id(), command.values(), written.rowIds(), access.orgId());
            listeners.orderedStream().forEach(listener -> listener.saved(mutation));
        }
        plugins.invoke(access.model(), access.version(), submit ? "submit.afterWrite" : "save.afterWrite", written.id(), access.orgId(), access.userId(), command.values());
        return written;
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
        boolean preparing = mode == Mode.PREPARE_DRAFT;
        String operation = submit ? "submit" : "save";
        var model = access.model();
        if (form.id() != null) {
            tables.requireEditable(model, access.orgId(), access.userId(), form.id(), form.version(), submit);
        } else if (model.dataPolicy() != null) {
            tables.requireCreate(model, access.orgId(), access.userId(), submit);
        }
        var previous = form.id() == null ? null : tables.detail(model, access.orgId(), access.userId(), form.id());
        form = BillValues.prepare(model, form, submit, access.userId(), previous, references);
        // 采用创建下推关联时冻结的策略，先检查输入与联动结果，再复核服务插件的最终输出。
        var locked = previous == null ? List.<String>of() : lockedFields(access, previous.id());
        verifyFields(access, form, previous, locked);
        plugins.validate(model);
        var values = new LinkedHashMap<>(form.values());
        var skipped = plugins.invoke(model, access.version(), operation + ".beforeWrite", form.id(), access.orgId(), access.userId(), values, preparing);
        if (!skipped.isEmpty()) {
            // 未完成写前加工时，候选字段和依赖这些值的检查均不能声称有效。
            var uncovered = new ArrayList<>(skipped);
            uncovered.add("写前加工未完成，未复核目标字段、引用范围和保存校验插件");
            return new Prepared(null, null, List.copyOf(uncovered));
        }
        // 写前插件只能修改已经绑定的单头值，最终类型、必填和引用仍由平台检查。
        var command = form.withData(values, form.entries());
        BillValues.verify(model, command, submit);
        verifyFields(access, command, previous, locked);
        // 下推完成后这些值无法再补录。仅对即将冻结的字段提前核对提交必填，其他字段照常允许暂存。
        if ((preparing || mode == Mode.PUSH) && model.sourceLockedFields() != null && model.operations().contains("submit")) {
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
        var unchecked = plugins.invoke(model, access.version(), operation + ".validate", form.id(), access.orgId(), access.userId(), values, preparing);
        return new Prepared(command, projection, unchecked);
    }
}
