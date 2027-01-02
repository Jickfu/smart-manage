package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.model.form.PushAllocationForm;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm.Quantity;
import sm.domain.sys.development.billconversion.model.vo.PushBatchVO;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillOperationLog;
import sm.system.json.CommandFingerprint;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class PushBatchTxService {
    private final BillPushMapper mapper;
    private final BillObjectGateway gateway;
    private final PushExecution execution;
    private final PushQuantities quantities;
    private final PushQuantityLedger ledger;
    private final PushBatchWriter writer;
    private final CurrentUserContext user;
    private final JsonMapper json;

    record Input(ConversionSnapshot snapshot, ConversionCompiler.Plan plan, ConversionCompiler.Detail detail,
            Map<Long, BillDocument> documents, BillDocument current, PushBatchVO replay) {
    }

    public Input load(PushBatchForm request) {
        validate(request);
        var replay = replay(request);
        return replay == null ? load(request, false) : new Input(null, null, null, null, null, replay);
    }

    private Input load(PushBatchForm request, boolean locking) {
        var release = mapper.published(request.ruleId(), request.publishedVersion(), request.objectKey());
        check(release != null, "转换规则版本已失效");
        var snapshot = json.readValue(release.definition(), ConversionSnapshot.class);
        var config = snapshot.rule().grouping();
        check(config != null, "请选择支持分组的规则");
        var plan = execution.compile(snapshot);
        var detail = plan.details().values().stream().filter(item -> item.sourceQuantity() != null).findFirst().orElseThrow();
        var documents = new TreeMap<Long, BillDocument>();
        var target = snapshot.target();
        execution.authorizeTarget(snapshot);
        BillDocument current = null;
        if (request.targetId() != null) {
            check(config.append() && !target.objectKey().equals(request.objectKey()), "规则不支持追加");
            current = read(target, request.targetId(), locking);
            var item = gateway.lookup(target.objectKey(), Set.of(request.targetId())).items().get(request.targetId());
            check(item != null && item.editable() && Objects.equals(current.header().version(), request.targetVersion()), "目标暂存单版本已变化或不可修改");
        }
        var selected = request.parts().stream().collect(Collectors.groupingBy(PushBatchForm.Part::id, TreeMap::new, Collectors.toList()));
        for (var group : selected.entrySet()) {
            var id = group.getKey();
            execution.authorize(snapshot, id);
            var source = read(snapshot.source(), id, locking);
            check(group.getValue().stream().allMatch(part -> part.version() == source.header().version()), "来源单据版本已变化");
            if (locking) {
                ledger.lock(request.expectedOrgId(), request.objectKey(), id, request.ruleId());
            }
            check(execution.available(snapshot, request.expectedOrgId(), id, request.ruleId()), "已有有效目标，不允许重复下推");
            check(plan.matches(source, request.businessDate()), "来源单据不符合下推条件");
            var groups = quantities.groups(plan, target.objectKey(), source, ledger.active(request.expectedOrgId(), request.objectKey(), id, request.ruleId()), request.businessDate());
            var entry = detail.rows().source().id();
            var totals = new HashMap<Long, BigDecimal>();
            for (var part : group.getValue()) {
                var one = PushQuantities.manual(groups, List.of(new Quantity(entry, part.rowId(), part.quantity())));
                totals.merge(part.rowId(), one.get(entry).get(part.rowId()), BigDecimal::add);
                check(part.mergeRowId() == null || current != null && PushGrouping.canMergeExisting(config), "合入原行须设置合行依据且不能有额外求和字段，请追加新行");
            }
            // 逐笔检查两端精度，总量只与来源的实际余额比较，允许拆分超出单行整数位数的原数量。
            for (var line : groups.getFirst().lines()) {
                check(totals.getOrDefault(line.row().id(), BigDecimal.ZERO).compareTo(line.remaining()) <= 0, "同一源行本次分配总量超过剩余量");
            }
            documents.put(id, source);
        }
        return new Input(snapshot, plan, detail, documents, current, null);
    }

    private BillDocument read(BillDescriptor definition, long id, boolean locking) {
        return locking ? gateway.lockSource(definition.objectKey(), definition.version(), id) : gateway.read(definition.objectKey(), definition.version(), id);
    }

    private void validate(PushBatchForm request) {
        check(request != null && Objects.equals(user.getOrgId(), request.expectedOrgId()) && request.objectKey() != null && request.ruleId() > 0 &&
                request.publishedVersion() > 0 && request.businessDate() != null && request.businessDate().getYear() > 0 && request.businessDate().getYear() <= 9999 &&
                request.requestId() != null && request.requestId().matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), "请核对当前组织、业务日期、规则版本与请求标识");
        check((request.targetId() == null) == (request.targetVersion() == null), "追加必须提供目标单和版本");
        check(request.parts() != null && !request.parts().isEmpty() && request.parts().size() <= 100 &&
                request.parts().stream().allMatch(part -> part != null && part.id() > 0 && part.version() >= 0 && part.rowId() > 0), "请选择1至100笔明细分配");
    }

    private PushBatchVO replay(PushBatchForm request) {
        if (request.confirmation() == null) {
            return null;
        }
        var org = request.expectedOrgId();
        var actor = user.getUserId();
        mapper.serialize("bill-push:request:" + org + ":" + actor + ":" + request.requestId());
        check(mapper.request(org, actor, request.requestId()) == null, "请求标识已用于单张下推");
        var previous = mapper.batch(org, actor, request.requestId());
        if (previous == null) {
            return null;
        }
        check(CommandFingerprint.of(request).equals(previous.fingerprint()), "同一请求不能更换分配或确认内容");
        var source = gateway.currentDefinition(request.objectKey(), BillDescriptor.Operation.READ);
        var ids = request.parts().stream().map(PushBatchForm.Part::id).collect(Collectors.toSet());
        var sourceAccess = gateway.lookup(source.objectKey(), ids);
        check(sourceAccess.items().keySet().containsAll(ids), "来源单据不可见");
        var links = mapper.requestLinks(previous.id());
        check(links.size() == request.parts().size(), "请求的原始关联不完整");
        var rowLinks = mapper.rows(links.toArray(Long[]::new));
        var targets = mapper.resultGroups(previous.id());
        check(!targets.isEmpty() && rowLinks.size() == links.size(), "请求的原始分配不完整");
        var targetAccess = gateway.lookup(targets.getFirst().targetKey(), targets.stream().map(BillPushMapper.ResultGroup::targetId).collect(Collectors.toSet()));
        check(rowLinks.stream().allMatch(row -> PushQuantityLedger.readable(row, sourceAccess, targetAccess)), "缺少原始分配数量的读取权限");
        var receipts = new ArrayList<PushReceiptVO>();
        for (var group : targets) {
            var target = gateway.currentDefinition(group.targetKey(), BillDescriptor.Operation.CREATE_DRAFT);
            var item = targetAccess.items().get(group.targetId());
            // 历史请求仍然有效。删除与失去可见范围都只回传合并计数，不能暴露目标标识。
            if (item == null) {
                continue;
            }
            receipts.add(new PushReceiptVO(group.targetKey(), target.name(), group.targetId(), item.number(), item.editable(), true));
        }
        return new PushBatchVO(null, List.of(), receipts, targets.size() - receipts.size());
    }

    public PushBatchVO finish(PushBatchForm request, Input input, List<PushGrouping.Group> groups, List<BillOperationLog.Sample> samples) {
        boolean committing = request.confirmation() != null;
        validate(request);
        var replay = replay(request);
        if (replay != null) {
            return replay;
        }
        var latest = load(request, committing);
        check(input.snapshot().equals(latest.snapshot()) && input.documents().equals(latest.documents()) && Objects.equals(input.current(), latest.current()), "单据、规则或引用已变化，请重新试算");
        check(request.targetId() == null || groups.size() == 1, "追加只能生成一个兼容的目标单头组");
        var target = input.snapshot().target();
        var previews = new ArrayList<PushBatchVO.Group>();
        for (var group : groups) {
            var prepared = writer.preview(input, group);
            check(prepared.head() != null && prepared.skipped().isEmpty(), "分组规则需要目标支持完整写前准备");
            previews.add(new PushBatchVO.Group(group.draft().bizDate().toString(), prepared, group.lines().stream()
                    .map(line -> line.stream().map(PushGrouping.Split::index).toList()).toList()));
        }
        // 确认必须绑定原操作者、完整命令和追加前的目标快照，避免重用另一张相容草稿的预览。
        var intent = new PushBatchForm(request.objectKey(), request.expectedOrgId(), request.ruleId(), request.publishedVersion(), request.businessDate(),
                request.requestId(), request.targetId(), request.targetVersion(), request.parts(), null);
        var digest = CommandFingerprint.of(List.of(user.getUserId(), intent, previews, input.documents(), input.snapshot().rule(),
                input.current() == null ? List.of() : List.of(input.current())));
        if (!committing) {
            return new PushBatchVO(digest, previews, List.of(), 0);
        }
        check(digest.equals(request.confirmation()), "分配或目标试算结果已变化，请重新确认");
        long parent = IdWorker.getId();
        check(mapper.insertRequest(parent, request.expectedOrgId(), user.getUserId(), request.requestId(), CommandFingerprint.of(request)) == 1, "请求保存失败");
        var origin = new PushExecution.Origin(request.expectedOrgId(), user.getUserId(), request.ruleId(), request.publishedVersion(), request.businessDate(), null, null);
        return execution.capture(origin, target, samples, trace -> {
            var receipts = new ArrayList<PushReceiptVO>();
            for (var group : groups) {
                long start = System.nanoTime();
                receipts.add(writer.save(parent, receipts.size(), input, group, origin));
                trace.phase(new BillOperationLog.Sample("conversion.target", request.targetId() == null ? "create" : "append",
                        Integer.toString(receipts.size()), System.nanoTime() - start, true));
            }
            return new PushBatchVO(null, List.of(), receipts, 0);
        });
    }

    public void reallocate(PushAllocationForm request) {
        check(request != null && Objects.equals(user.getOrgId(), request.expectedOrgId()) && request.objectKey() != null &&
                request.id() > 0 && request.rowId() > 0 && request.shares() != null && request.shares().size() >= 2, "请核对组织、目标行和分配数量");
        writer.reallocate(request);
    }
}
