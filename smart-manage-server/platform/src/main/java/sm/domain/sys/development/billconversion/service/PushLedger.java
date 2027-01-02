package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.contract.ConversionPlugin;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.FrozenField;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Row;
import sm.domain.sys.development.billconversion.model.entity.BillPushEntity;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraftReceipt;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.contract.BillWriteback;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 绑定真实目标行并登记贡献，所有方法均在调用方持有的单据写事务中执行。 */
@Component
@RequiredArgsConstructor
class PushLedger implements BillMutationListener, BillPublicationGuard {
    private final CurrentUserContext user;
    private final BillPushMapper mapper;
    private final BillWriteback writeback;
    private final BillObjectGateway gateway;
    private final PushQuantityLedger quantities;

    @Override
    public void validate(BillDescriptor next) {
        quantities.validate(next);
        // 同一业务表跨组织共用，发布前检查所有有效关联，不能把累计字段改为人工录入或反向参与累计。
        for (var use : mapper.activeFields(next.objectKey())) {
            var field = next.fields().stream().filter(item -> item.id().equals(use.fieldId())).findFirst().orElse(null);
            check(field != null && field.accumulator() == use.receiver(), "不能改变有效下推关联的反写字段用途：" + (field == null ? use.fieldId() : field.name()));
        }
    }

    static Map<String, List<String>> rowKeys(Map<String, List<Long>> sources) {
        // 每个分录按源行逐行生成。临时键仅在当前目标分录内唯一，不依赖目标保存后的顺序。
        return sources.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey,
                item -> item.getValue().stream().map(String::valueOf).toList()));
    }

    ConversionPlugin.Receipt record(PushExecution.Origin request, BillDocument source, ConversionSnapshot snapshot, ConversionCompiler.Plan plan, Map<String, List<Long>> sources,
            BillDraftReceipt receipt, BillDocument created, Map<String, Map<Long, BigDecimal>> selected) {
        long pushId = register(request, source, snapshot, created, receipt.lockedFields(), null);
        List<Row> links = new ArrayList<>();
        for (var detail : plan.details().values()) {
            if (detail.rows() == null) {
                continue;
            }
            String key = detail.target().key();
            var ids = receipt.rowIds().getOrDefault(key, Map.of());
            var rows = sources.get(key);
            check(ids.size() == rows.size(), "下推明细回执不完整");
            // 提供方的回执只能关联刚创建的目标分录，不能误挂到另一单的同名分录。
            var persisted = created.entries().getOrDefault(key, List.of()).stream().collect(Collectors.toMap(BillDocument.Row::id, row -> row));
            check(persisted.keySet().containsAll(ids.values()), "明细回执与目标单据不符");
            var sourceEntry = detail.rows().source().id();
            var amounts = selected.getOrDefault(sourceEntry, Map.of());
            if (detail.sourceQuantity() != null) {
                check(rows.size() == amounts.size() && amounts.keySet().containsAll(rows), "所选明细与下推回执不符");
            }
            for (long sourceId : rows) {
                Long targetId = ids.get(Long.toString(sourceId));
                check(targetId != null && targetId > 0, "目标明细未返回有效行标识");
                if (detail.sourceQuantity() == null) {
                    links.add(new Row(pushId, sourceEntry, sourceId, detail.target().id(), targetId, false, null, null, null, null));
                } else {
                    // 目标保存可能包含独立插件或联动。只有实际写入与用户选择一致才能登记原请求和额度。
                    var amount = ConversionType.quantity(detail.targetQuantity(), persisted.get(targetId));
                    check(amount.compareTo(amounts.get(sourceId)) == 0, "目标明细保存的数量与本次下推数量不一致");
                    links.add(new Row(pushId, sourceEntry, sourceId, detail.target().id(), targetId, false,
                            detail.sourceQuantity().id(), detail.targetQuantity().id(), amount, amount));
                }
            }
        }
        if (!links.isEmpty()) {
            check(mapper.connect(links) == links.size(), "下推明细关联保存失败");
        }
        var deltas = new LinkedHashMap<String, BigDecimal>();
        if (!snapshot.rule().writebacks().isEmpty()) {
            for (var binding : snapshot.rule().writebacks()) {
                BigDecimal amount = amount(snapshot.target(), binding.targetFieldId(), created.head().values());
                check(mapper.contribute(pushId, binding.sourceFieldId(), binding.targetFieldId(), amount) == 1, "首次反写记账失败");
                deltas.put(binding.sourceFieldId(), amount);
            }
            writeback.accumulate(snapshot.source().objectKey(), source.header().id(), deltas);
        }
        return new ConversionPlugin.Receipt(pushId, request.ruleId(), request.publishedVersion(), request.orgId(), request.userId(),
                snapshot.source().objectKey(), source.header().id(), snapshot.target().objectKey(), receipt.id(),
                links.stream().map(row -> new ConversionPlugin.Link(row.sourceEntry(), row.sourceRowId(), row.targetEntry(), row.targetRowId())).toList(), deltas);
    }

    @Override
    public List<String> lockedFields(String objectKey, long id) {
        return mapper.lockedFields(objectKey, id);
    }

    @Override
    public Set<String> frozenFields(String objectKey) {
        return mapper.frozenFieldIds(objectKey);
    }

    @Override
    public Map<Long, Set<String>> frozenFields(String objectKey, Set<Long> ids) {
        return byTarget(mapper.frozenFields(objectKey, ids.toArray(Long[]::new)).stream());
    }

    @Override
    public Map<Long, Set<String>> backfillProtectedFields(String objectKey, Set<Long> ids) {
        // 空金额也已按零登记。只能由正常业务保存同步调整源单与贡献记录，不能在结构升级中直接改写。
        var targets = ids.toArray(Long[]::new);
        return byTarget(Stream.concat(mapper.frozenFields(objectKey, targets).stream(), mapper.contributionFields(objectKey, targets).stream()));
    }

    private static Map<Long, Set<String>> byTarget(Stream<FrozenField> fields) {
        return fields.collect(Collectors.groupingBy(FrozenField::targetId, Collectors.mapping(FrozenField::fieldId, Collectors.toSet())));
    }

    @Override
    public void saved(BillMutation mutation) {
        long orgId = mutation.orgId();
        quantities.verifySource(mutation);
        var incoming = mapper.lockIncoming(orgId, mutation.objectKey(), mutation.id());
        var shared = quantities.shared(incoming);
        for (var relation : incoming) {
            adjust(relation, mutation);
            updateRows(relation, mutation.rowIds(), shared);
        }
    }

    @Override
    public void deleting(String objectKey, long id, long orgId) {
        check(!mapper.hasDownstream(orgId, objectKey, id), "单据仍有有效下游，请先处理下游单据");
        for (var relation : mapper.lockIncoming(orgId, objectKey, id)) {
            adjust(relation, null);
            updateRows(relation, Set.of(), Map.of());
            check(mapper.markDeleted(relation.getId(), relation.getVersion(), user.getUserId()) == 1, "下推关系已变化，请刷新后重试");
        }
    }

    private void updateRows(BillPushEntity relation, Set<Long> retained, Map<Long, BigDecimal> shared) {
        long pushId = relation.getId();
        var links = mapper.rows(pushId);
        // 单头反写可能锁定源单，必须先处理单头再取得额度锁，不能与下推按逆序加锁。
        quantities.adjust(relation, links, retained, shared);
        var removed = links.stream().filter(row -> !row.deleted() && !retained.contains(row.targetRowId())).map(Row::targetRowId).toList();
        if (!removed.isEmpty()) {
            check(mapper.detach(pushId, removed) == removed.size(), "下推明细关联已变化，请刷新后重试");
        }
    }

    private void adjust(BillPushEntity relation, BillMutation mutation) {
        var contributions = mapper.amounts(relation.getId());
        if (contributions.isEmpty()) {
            return;
        }
        // 延用生成时绑定的稳定字段标识，绝不按规则的新版本重新计算历史贡献。删除只扣该单最后一次贡献。
        var target = mutation == null ? null : gateway.currentDefinition(relation.getTargetKey(), Operation.READ);
        var deltas = new LinkedHashMap<String, BigDecimal>();
        for (var previous : contributions) {
            var value = mutation == null ? BigDecimal.ZERO : amount(target, previous.targetField(), mutation.values());
            var delta = value.subtract(previous.contribution());
            if (delta.signum() != 0) {
                check(mapper.adjust(relation.getId(), previous, value) == 1, "反写贡献已变化，请刷新后重试");
                deltas.put(previous.sourceField(), delta);
            }
        }
        if (!deltas.isEmpty()) {
            writeback.accumulate(relation.getSourceKey(), relation.getSourceId(), deltas);
        }
    }

    private static BigDecimal amount(BillDescriptor descriptor, String fieldId, Map<String, Object> values) {
        var field = descriptor.fields().stream().filter(item -> item.id().equals(fieldId)).findFirst().orElse(null);
        check(field != null && !field.accumulator() && Set.of("INTEGER", "DECIMAL").contains(field.type()) && values.containsKey(field.key()), "无法读取原反写绑定的数值字段");
        var value = values.get(field.key());
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }

    long register(PushExecution.Origin request, BillDocument source, ConversionSnapshot snapshot, BillDocument created, List<String> lockedFields, Long groupId) {
        var relation = new BillPushEntity();
        relation.setBatchGroupId(groupId);
        relation.setOrgId(request.orgId());
        relation.setCreateUser(request.userId());
        relation.setWorkflowInstanceId(request.workflowInstanceId());
        relation.setRequestId(request.requestId());
        relation.setRuleId(request.ruleId());
        relation.setPublishedVersion(request.publishedVersion());
        relation.setSourceKey(snapshot.source().objectKey());
        relation.setSourceId(source.header().id());
        relation.setSourceVersion(source.header().version());
        relation.setBusinessDate(request.businessDate());
        relation.setTargetKey(snapshot.target().objectKey());
        relation.setTargetId(created.header().id());
        relation.setTargetNumber(created.header().number());
        relation.setVersion(0);
        check(mapper.insert(relation) == 1, "下推关联保存失败");
        long pushId = relation.getId();
        if (!lockedFields.isEmpty()) {
            check(mapper.protect(pushId, lockedFields) == lockedFields.size(), "保存下推字段保护失败");
        }
        return pushId;
    }
}
