package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Row;
import sm.domain.sys.development.billconversion.model.form.PushAllocationForm;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraftEditor;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPreparation;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 只在请求事务中调用。分配身份与业务行独立，合入原行时先登记增量，再走目标保存器复核整行。 */
@Component
@RequiredArgsConstructor
class PushBatchWriter {
    private final BillObjectGateway gateway;
    private final BillDraftEditor editor;
    private final BillPushMapper mapper;
    private final PushLedger ledger;
    private final PushQuantityLedger quantities;

    BillPreparation preview(PushBatchTxService.Input input, PushGrouping.Group group) {
        var target = input.snapshot().target();
        if (input.current() == null) {
            return gateway.prepareDraft(target.objectKey(), target.version(), group.draft());
        }
        // 新单的默认值不能用于原单。先按原单整单准备，再按分配顺序投影行和合计。
        var prepared = editor.prepareAmend(appendChange(input, group));
        var rows = new ArrayList<BillDocument.Data>();
        for (int index = 0; index < group.lines().size(); index++) {
            var id = mergeId(group, index);
            var row = id == null ? prepared.added().get(Integer.toString(index)) : prepared.merged().get(id);
            check(row != null, "无法定位追加后的明细");
            rows.add(row);
        }
        return new BillPreparation(prepared.head(), Map.of(input.detail().target().key(), rows), List.of());
    }

    private BillDraftEditor.Change appendChange(PushBatchTxService.Input input, PushGrouping.Group group) {
        var descriptor = input.snapshot().target();
        var current = input.current();
        var draft = group.draft();
        check(Objects.equals(draft.bizDate(), current.header().bizDate()), "本次业务日期与原草稿不一致，请调整日期或新建目标单");
        compatible(descriptor.fields(), draft.values(), current.head().values(), null);
        var detail = input.detail();
        var entry = detail.target();
        var rows = current.entries().getOrDefault(entry.key(), List.of()).stream().collect(Collectors.toMap(BillDocument.Row::id, item -> item));
        var changes = new LinkedHashMap<Long, String>();
        var added = new ArrayList<Map<String, Object>>();
        var keys = new ArrayList<String>();
        // 原单金额反写没有跨来源分摊语义。追加会使其他来源的金额计入最初的申请。
        check(!mapper.hasContributions(draft.expectedOrgId(), descriptor.objectKey(), current.header().id()), "已有金额反写的暂存单不能追加，请另行生成");
        var active = mapper.allocations(draft.expectedOrgId(), descriptor.objectKey(), current.header().id(), null, null, null);
        for (int index = 0; index < group.lines().size(); index++) {
            var value = draft.entries().get(entry.key()).get(index);
            var id = mergeId(group, index);
            if (id == null) {
                added.add(value);
                keys.add(Integer.toString(index));
                continue;
            }
            var row = rows.get(id);
            check(row != null && !changes.containsKey(id), "请选择不同的有效合入行");
            var linked = active.stream().filter(item -> item.targetRowId() == id).toList();
            check(!linked.isEmpty() && linked.stream().allMatch(item -> item.targetEntry().equals(entry.id()) &&
                    detail.targetQuantity().id().equals(item.targetQuantityField()) && item.sourceKey().equals(input.snapshot().source().objectKey())
                    && item.sourceEntry().equals(detail.rows().source().id()) && detail.sourceQuantity().id().equals(item.sourceQuantityField())), "只能合入同一计量关系的已关联明细");
            compatible(entry.fields(), value, row.data().values(), detail.targetQuantity().id());
            var original = ConversionType.quantity(detail.targetQuantity(), row);
            var quantity = original.add(new BigDecimal(value.get(detail.targetQuantity().key()).toString()));
            var text = quantity.stripTrailingZeros().toPlainString();
            ConversionType.of(detail.targetQuantity()).validate(text);
            changes.put(id, text);
        }
        check(rows.size() + added.size() <= 100, "追加后明细超过100行");
        return new BillDraftEditor.Change(descriptor.objectKey(), descriptor.version(), draft.expectedOrgId(), current.header().id(),
                current.header().version(), entry.id(), detail.targetQuantity().id(), changes, added, keys);
    }

    private static void compatible(List<BillDescriptor.Field> fields, Map<String, Object> supplied, Map<String, Object> stored, String quantity) {
        for (var field : fields) {
            if (supplied.containsKey(field.key()) && !field.id().equals(quantity)) {
                check(stored.containsKey(field.key()) && PushGrouping.same(field, supplied.get(field.key()), stored.get(field.key())),
                        "已有草稿与本次分配的字段不一致：" + field.name());
            }
        }
    }

    private static Long mergeId(PushGrouping.Group group, int index) {
        return group.lines().get(index).getFirst().part().mergeRowId();
    }

    PushReceiptVO save(long parent, int sort, PushBatchTxService.Input input, PushGrouping.Group group, PushExecution.Origin origin) {
        var target = input.snapshot().target();
        var entry = input.detail().target();
        var draft = group.draft();
        long groupId = IdWorker.getId();
        BillDraftReceipt receipt;
        BillDocument saved;
        if (input.current() == null) {
            var keys = IntStream.range(0, group.lines().size()).mapToObj(Integer::toString).toList();
            receipt = gateway.createDraftWithReceipt(target.objectKey(), target.version(), draft, Map.of(entry.key(), keys));
            saved = gateway.read(target.objectKey(), target.version(), receipt.id());
            check(mapper.insertGroup(groupId, parent, sort, target.objectKey(), receipt.id(), saved.header().version(), false) == 1, "分组登记失败");
        } else {
            var change = appendChange(input, group);
            check(mapper.insertGroup(groupId, parent, sort, target.objectKey(), change.id(), change.version() + 1, true) == 1, "追加记录登记失败");
            for (int index = 0; index < group.lines().size(); index++) {
                Long id = mergeId(group, index);
                if (id != null) {
                    connect(groupId, origin, input, group.lines().get(index), input.current(), id, List.of());
                }
            }
            receipt = editor.amend(change);
            saved = gateway.read(target.objectKey(), target.version(), receipt.id());
            check(saved.header().version() == change.version() + 1, "追加版本不一致");
        }
        compatible(target.fields(), draft.values(), saved.head().values(), null);
        var persisted = saved.entries().get(entry.key()).stream().collect(Collectors.toMap(BillDocument.Row::id, item -> item));
        for (int index = 0; index < group.lines().size(); index++) {
            var id = mergeId(group, index);
            var values = draft.entries().get(entry.key()).get(index);
            if (id != null) {
                compatible(entry.fields(), values, persisted.get(id).data().values(), input.detail().targetQuantity().id());
                continue;
            }
            var rowId = receipt.rowIds().getOrDefault(entry.key(), Map.of()).get(Integer.toString(index));
            check(rowId != null && persisted.containsKey(rowId), "分组明细回执不完整");
            compatible(entry.fields(), values, persisted.get(rowId).data().values(), null);
            connect(groupId, origin, input, group.lines().get(index), saved, rowId, receipt.lockedFields());
        }
        return new PushReceiptVO(target.objectKey(), target.name(), saved.header().id(), saved.header().number(), true, false);
    }

    private void connect(long groupId, PushExecution.Origin origin, PushBatchTxService.Input input, List<PushGrouping.Split> splits, BillDocument saved, long rowId, List<String> locked) {
        var detail = input.detail();
        var links = new ArrayList<Row>();
        for (var split : splits) {
            var part = split.part();
            var amount = new BigDecimal(part.quantity());
            long pushId = ledger.register(origin, input.documents().get(part.id()), input.snapshot(), saved, locked, groupId);
            links.add(new Row(pushId, detail.rows().source().id(), part.rowId(), detail.target().id(), rowId, false,
                    detail.sourceQuantity().id(), detail.targetQuantity().id(), amount, amount));
        }
        check(mapper.connect(links) == links.size(), "目标行分配登记失败");
    }

    /** 调量强制提交该行全部有效分配。权限筛掉的来源绝不能当作零分配被移除。 */
    void reallocate(PushAllocationForm request) {
        var key = request.objectKey();
        var target = gateway.currentDefinition(key, BillDescriptor.Operation.READ);
        var current = gateway.lockSource(key, target.version(), request.id());
        var item = gateway.lookup(key, Set.of(request.id())).items().get(request.id());
        check(item != null && item.editable() && current.header().version() == request.version(), "目标单据已变化或不可修改");
        var active = mapper.allocations(request.expectedOrgId(), key, request.id(), null, null, null).stream()
                .filter(line -> line.targetRowId() == request.rowId() && line.quantity() != null).toList();
        check(active.size() == request.shares().size(), "分配记录已变化或不完整，请刷新后核对");
        var first = active.getFirst();
        var amounts = new HashMap<Long, BigDecimal>();
        for (var share : request.shares()) {
            check(share != null && share.relationId() > 0, "请选择有效的分配记录");
            var amount = PushQuantities.amount(share.quantity());
            check(amounts.putIfAbsent(share.relationId(), amount) == null, "分配记录重复");
        }
        var total = BigDecimal.ZERO;
        // 查询固定按源对象、单据、规则排序。先锁目标单，再按相同次序锁来源并核对余额。
        for (var line : active) {
            var amount = amounts.get(line.pushId());
            check(amount != null && first.targetEntry().equals(line.targetEntry()) && first.targetQuantityField().equals(line.targetQuantityField()), "分配关系不匹配");
            quantities.redistribute(request.expectedOrgId(), line, amount);
            total = total.add(amount);
        }
        quantities.verifyRedistribution(request.expectedOrgId(), active);
        editor.amend(new BillDraftEditor.Change(key, target.version(), request.expectedOrgId(), request.id(), request.version(),
                first.targetEntry(), first.targetQuantityField(), Map.of(request.rowId(), total.stripTrailingZeros().toPlainString()), List.of(), List.of()));
    }
}
