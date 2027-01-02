package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.QuantityChange;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Row;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Usage;
import sm.domain.sys.development.billconversion.model.entity.BillPushEntity;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 已推量只来自有效行关联。源单保存、下推及目标变更均在各自单据写事务中复核，绝不将派生值写入源单。 */
@Component
@RequiredArgsConstructor
class PushQuantityLedger {
    private static final String BINDING_CONFLICT = "同一规则仍有未计量或数量绑定不同的下游明细，请先处理已有下游";
    private final BillPushMapper mapper;
    private final BillObjectGateway gateway;

    /** 先取得源单行锁，再串行该单同一规则的占用。代码单据的读取只持有共享锁，不能只依赖单据版本。 */
    void lock(long orgId, String sourceKey, long sourceId, long ruleId) {
        mapper.serialize("bill-push:rule:" + orgId + ":" + sourceKey + ":" + sourceId + ":" + ruleId);
    }

    /** 候选按同张源单一次读取，正式下推只复核指定规则。关联删除后不再占用，版本和操作人不切分额度。 */
    Map<Long, List<Usage>> byRule(long orgId, String sourceKey, long sourceId) {
        return mapper.usages(orgId, sourceKey, sourceId, null).stream().collect(Collectors.groupingBy(Usage::ruleId));
    }

    List<Usage> active(long orgId, String sourceKey, long sourceId, long ruleId) {
        return mapper.usages(orgId, sourceKey, sourceId, ruleId);
    }

    Map<String, Map<Long, BigDecimal>> used(ConversionCompiler.Plan plan, String targetKey, List<Usage> usages, Map<String, BillLookup> targets) {
        var result = new HashMap<String, Map<Long, BigDecimal>>();

        for (var detail : plan.details().values()) {
            if (detail.sourceQuantity() != null) {
                var target = targets.computeIfAbsent(targetKey, key -> gateway.lookup(key, Set.of()));
                check(target.readable(detail.target().id(), detail.targetQuantity().id()), "目标数量字段不可读");
                result.put(detail.rows().source().id(), new HashMap<>());
            }
        }
        for (var usage : usages) {
            var detail = plan.details().get(usage.targetEntry());
            var source = result.get(usage.sourceEntry());
            // 不能将未计量的活跃行当作零，也不能通过停用数量绑定或更换两端字段绕开原有占用。
            if (usage.quantity() == null) {
                check(source == null && (detail == null || detail.targetQuantity() == null), BINDING_CONFLICT);
            } else {
                check(source != null && detail != null && detail.sourceQuantity() != null && detail.rows().source().id().equals(usage.sourceEntry())
                        && usage.sourceQuantityField().equals(detail.sourceQuantity().id())
                        && usage.targetQuantityField().equals(detail.targetQuantity().id()), BINDING_CONFLICT);
                source.put(usage.sourceRowId(), usage.quantity());
            }
        }
        return result;
    }

    /** 数量绑定冻结到原分录与字段标识，不能把存量目标数量改成计算字段。 */
    void validate(BillDescriptor next) {
        for (var binding : mapper.activeQuantityFields(next.objectKey())) {
            var field = quantityField(next, binding.entryId(), binding.fieldId());
            check(!binding.target() || field.writable(), "有效下游明细的数量字段必须可写");
        }
    }

    /** 改量、删行和整单冲回均不改变请求内容。 */
    static Map<String, Map<Long, BigDecimal>> original(List<Row> rows) {
        return rows.stream().filter(row -> row.originalQuantity() != null)
                .collect(Collectors.groupingBy(Row::sourceEntry, Collectors.toMap(Row::sourceRowId, row -> row.originalQuantity().stripTrailingZeros())));
    }

    List<Row> requireReadable(long pushId, String sourceKey, String targetKey) {
        var rows = mapper.rows(pushId).stream().filter(row -> row.quantity() != null).toList();
        if (!rows.isEmpty()) {
            var source = gateway.lookup(sourceKey, Set.of());
            var target = sourceKey.equals(targetKey) ? source : gateway.lookup(targetKey, Set.of());
            if (!rows.stream().allMatch(row -> readable(row, source, target))) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "缺少下推数量字段的读取权限");
            }
        }
        return rows;
    }

    static boolean readable(Row row, BillLookup source, BillLookup target) {
        return source.readable(row.sourceEntry(), row.sourceQuantityField()) && target.readable(row.targetEntry(), row.targetQuantityField());
    }

    /** 源单保存已锁住单头。这里只核验每条规则各自的已推量，不合并不同规则的额度。 */
    void verifySource(BillMutation mutation) {
        var usages = mapper.usages(mutation.orgId(), mutation.objectKey(), mutation.id(), null);
        check(usages.stream().allMatch(usage -> mutation.rowIds().contains(usage.sourceRowId())), "存在有效下游明细，不能移除对应的源行");
        if (usages.stream().anyMatch(usage -> usage.quantity() != null)) {
            verifyLimits(read(mutation.objectKey(), mutation.id(), false), usages);
        }
    }

    /** 只读一次当前已落库的目标单。按真实行 ID 核对，不依赖页面顺序或未经业务校验的请求值。 */
    Map<Long, BigDecimal> shared(List<BillPushEntity> incoming) {
        if (incoming.size() < 2) {
            return Map.of();
        }
        var groups = mapper.rows(incoming.stream().map(BillPushEntity::getId).toArray(Long[]::new)).stream()
                .filter(row -> !row.deleted() && row.quantity() != null).collect(Collectors.groupingBy(Row::targetRowId));
        var result = new HashMap<Long, BigDecimal>();
        groups.forEach((id, rows) -> {
            if (rows.size() > 1) {
                result.put(id, rows.stream().map(Row::quantity).reduce(BigDecimal.ZERO, BigDecimal::add));
            }
        });
        return result;
    }

    void adjust(BillPushEntity relation, List<Row> links, Set<Long> retained) {
        adjust(relation, links, retained, Map.of());
    }

    void adjust(BillPushEntity relation, List<Row> links, Set<Long> retained, Map<Long, BigDecimal> shared) {
        var measured = links.stream().filter(row -> !row.deleted() && row.quantity() != null).toList();
        if (measured.isEmpty()) {
            return;
        }
        var rows = measured.stream().filter(row -> retained.contains(row.targetRowId())).toList();
        var changes = new ArrayList<QuantityChange>();
        if (!rows.isEmpty()) {
            var target = read(relation.getTargetKey(), relation.getTargetId(), false);
            for (var row : rows) {
                var quantity = target.quantity(row.targetEntry(), row.targetQuantityField(), row.targetRowId());
                // 合并行不能把整行数量分别写给每一张来源。调整需先逐笔分配，再由保存统一校验。
                if (shared.containsKey(row.targetRowId())) {
                    check(quantity.compareTo(shared.get(row.targetRowId())) == 0, "合并行请在上下游中分配数量后再保存");
                } else if (quantity.compareTo(row.quantity()) != 0) {
                    changes.add(new QuantityChange(row.targetEntry(), row.targetRowId(), quantity));
                }
            }
        }
        if (changes.isEmpty() && rows.size() == measured.size()) {
            return;
        }
        // 仅释放占用时不增加源单读取要求。实际改量必须在锁内重新读取源单并按最新额度校验。
        var source = changes.isEmpty() ? null : read(relation.getSourceKey(), relation.getSourceId(), true);
        lock(relation.getOrgId(), relation.getSourceKey(), relation.getSourceId(), relation.getRuleId());
        if (source != null) {
            check(mapper.changeQuantities(relation.getId(), changes) == changes.size(), "下推明细数量已变化，请刷新后重试");
            verifyLimits(source, mapper.usages(relation.getOrgId(), relation.getSourceKey(), relation.getSourceId(), relation.getRuleId()));
        }
    }

    private static void verifyLimits(Document source, List<Usage> usages) {
        for (var usage : usages) {
            if (usage.quantity() != null) {
                var limit = source.quantity(usage.sourceEntry(), usage.sourceQuantityField(), usage.sourceRowId());
                check(limit.compareTo(usage.quantity()) >= 0, "同一规则的有效下游明细数量合计不能超过对应源行数量");
            }
        }
    }

    private Document read(String objectKey, long id, boolean lockSource) {
        var definition = gateway.currentDefinition(objectKey, Operation.READ);
        var data = lockSource ? gateway.lockSource(objectKey, definition.version(), id) : gateway.read(objectKey, definition.version(), id);
        var entries = new HashMap<String, Map<Long, BillDocument.Row>>();
        for (var entry : definition.entries()) {
            entries.put(entry.id(), data.entries().getOrDefault(entry.key(), List.of()).stream().collect(Collectors.toMap(BillDocument.Row::id, row -> row)));
        }
        return new Document(definition, entries);
    }

    private record Document(BillDescriptor definition, Map<String, Map<Long, BillDocument.Row>> entries) {
        BigDecimal quantity(String entryId, String fieldId, long rowId) {
            var row = entries.getOrDefault(entryId, Map.of()).get(rowId);
            check(row != null, "无法读取已关联的单据明细行");
            return ConversionType.quantity(quantityField(definition, entryId, fieldId), row);
        }
    }

    private static BillDescriptor.Field quantityField(BillDescriptor definition, String entryId, String fieldId) {
        return definition.entries().stream().filter(entry -> entry.id().equals(entryId)).flatMap(entry -> entry.fields().stream())
                .filter(field -> field.id().equals(fieldId) && Set.of("DECIMAL", "INTEGER").contains(field.type())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "有效下推关联使用的数量字段不存在或类型不符"));
    }

    void redistribute(long orgId, BillPushMapper.Allocation line, BigDecimal value) {
        var source = read(line.sourceKey(), line.sourceId(), true);
        lock(orgId, line.sourceKey(), line.sourceId(), line.ruleId());
        requireReadable(line.pushId(), line.sourceKey(), line.targetKey());
        var sourceField = quantityField(source.definition(), line.sourceEntry(), line.sourceQuantityField());
        ConversionType.of(sourceField).validate(value.toPlainString());
        var change = new QuantityChange(line.targetEntry(), line.targetRowId(), value);
        check(mapper.changeQuantities(line.pushId(), List.of(change)) == 1, "分配行已变化，请重新打开单据");
    }

    void verifyRedistribution(long orgId, List<BillPushMapper.Allocation> lines) {
        record Source(String key, long id, long ruleId) {
        }
        // 所有分配更新完成再核对。允许同一源行的不同分配互相调剂。
        lines.stream().map(line -> new Source(line.sourceKey(), line.sourceId(), line.ruleId())).distinct().forEach(source -> verifyLimits(read(source.key(), source.id(), false), mapper.usages(orgId, source.key(), source.id(), source.ruleId())));
    }
}
