package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 按单据策略核对本次选材和历史留档。附件的转正与清理由主单事务统一发起。 */
@Component
@RequiredArgsConstructor
class BillAttachments {
    private final BillAttachmentStore store;
    private final AttachmentGateway gateway;

    static void validate(BillDefinitionForm model) {
        var spec = model.attachments();
        if (spec != null) {
            check(!model.hasMasterData(), "基础资料不支持整单附件");
            check(spec.title() != null && !spec.title().isBlank() && spec.title().length() <= 100 && !spec.title().contains("\0"), "附件标题必填且最多100个字符");
            check(spec.maxCount() == null || spec.maxCount() >= 1 && spec.maxCount() <= 100, "附件件数上限应为1至100");
            check(!spec.requiredOnSubmit() || model.operations().contains("submit"), "提交必传附件需要启用提交操作");
        }
    }

    record Selection(Set<Long> previous, Set<Long> selected, List<Long> removed) {
    }

    Selection selection(Access access, BillSaveForm form, long id, boolean submit) {
        var spec = access.model().attachments();
        var ids = form.attachmentIds();
        var sessions = form.attachmentUploadSessions();
        if (spec == null) {
            check(ids == null && sessions == null, "该单据未启用附件");
            return null;
        }
        String key = access.model().objectKey();
        Set<Long> previous = form.id() == null ? Set.of() : store.selected(key, id);
        Set<Long> selected = ids == null ? previous : new HashSet<>(ids);
        check(ids == null || ids.size() == selected.size() && ids.stream().allMatch(value -> value != null && value > 0), "附件标识无效或重复");
        check(sessions == null || ids != null && selected.containsAll(sessions.keySet()), "附件上传会话与选择不一致");
        check(!submit || !spec.requiredOnSubmit() || !selected.isEmpty(), "请上传" + spec.title());
        check(spec.maxCount() == null || selected.size() <= spec.maxCount(), spec.title() + "最多允许" + spec.maxCount() + "件");
        if (ids == null || selected.equals(previous)) {
            return null;
        }
        Set<Long> retained = form.id() == null ? Set.of() : store.retained(key, id);
        // 移除历史材料后，不能通过猜测文件ID重新引用仅历史参与人可见的附件。
        check(selected.stream().noneMatch(value -> retained.contains(value) && !previous.contains(value)), "只能使用本单当前附件或新上传的文件");
        var removed = previous.stream().filter(value -> !selected.contains(value) && !retained.contains(value)).sorted().toList();
        return new Selection(previous, selected, removed);
    }

    void replace(Access access, long id, Selection selection) {
        var key = access.model().objectKey();
        if (!access.model().attachments().allowRemark() && !selection.selected().isEmpty()) {
            var added = gateway.listForAggregate(key, Long.toString(id)).stream()
                    .filter(file -> selection.selected().contains(file.getId()) && !selection.previous().contains(file.getId()));
            check(added.noneMatch(file -> file.getRemark() != null && !file.getRemark().isBlank()), "该单据不允许填写附件备注");
        }
        store.replace(key, id, selection.selected());
    }

    void clear(String key, long id) {
        store.replace(key, id, Set.of());
    }

    BillRecordVO detail(Access access, BillRecordVO record) {
        if (access.model().attachments() == null) {
            return record;
        }
        String key = access.model().objectKey();
        var files = gateway.listByBiz(key, record.id().toString());
        var retained = store.retained(key, record.id());
        return record.withAttachments(files, files.stream().map(AttachmentReference::getId).filter(retained::contains).toList());
    }

    /** 冻结实际选材，忽略已从当前单据移除、仅用于历史审批的旧件。 */
    BillRecordVO snapshot(Access access, BillRecordVO record) {
        if (access.model().attachments() == null) {
            return record;
        }
        String key = access.model().objectKey();
        var ids = store.selected(key, record.id());
        var files = gateway.listForAggregate(key, record.id().toString()).stream().filter(file -> ids.contains(file.getId())).toList();
        BillChecks.current(files.size() == ids.size());
        return record.withAttachments(files, files.stream().map(AttachmentReference::getId).toList());
    }

    void retain(Access access, BillRecordVO record, long instanceId) {
        if (record.attachments() != null) {
            store.retain(access.model().objectKey(), record.id(), instanceId, record.attachments().size());
        }
    }
}
