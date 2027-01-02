package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.contract.ConversionStatistics;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 按持久化分配读取，目标状态来自同一授权查询，审批未通过的占用不能计为已履行。 */
@Component
@RequiredArgsConstructor
class DefaultConversionStatistics implements ConversionStatistics {
    private final BillPushMapper mapper;
    private final BillObjectGateway gateway;
    private final CurrentUserContext user;
    private final JsonMapper json;

    @Override
    public List<Binding> bindings(String sourceKey) {
        var result = new ArrayList<Binding>();
        for (var release : mapper.candidates(Set.of(sourceKey))) {
            var snapshot = json.readValue(release.definition(), ConversionSnapshot.class);
            for (var entry : snapshot.rule().entries()) {
                if (entry.hasQuantityBinding()) {
                    result.add(new Binding(release.ruleId(), release.number(), sourceKey, entry.sourceEntryId(), entry.sourceQuantityFieldId(), snapshot.target().objectKey()));
                }
            }
        }
        return List.copyOf(result);
    }

    @Override
    public List<Allocation> allocations(Binding binding, Set<Source> sources) {
        if (sources.isEmpty()) {
            return List.of();
        }
        check(bindings(binding.sourceKey()).contains(binding), "报表的计量规则已发生变化，请重新绑定");
        var ids = sources.stream().map(Source::billId).collect(Collectors.toSet());
        var upstream = gateway.lookup(binding.sourceKey(), ids);
        check(upstream.items().keySet().containsAll(ids) && upstream.readable(binding.entryId(), binding.quantityFieldId()), "来源单据或数量不可读");
        var all = mapper.allocations(user.getOrgId(), binding.sourceKey(), null, binding.ruleId(), binding.entryId(), ids.toArray(Long[]::new));
        check(all.size() <= 5000, "历史分配超过5000笔，请缩小报表查询范围");
        var records = all.stream().filter(item -> sources.contains(new Source(item.sourceId(), item.sourceRowId()))).toList();
        var active = records.stream().filter(item -> !item.billDeleted()).map(BillPushMapper.Allocation::targetId).collect(Collectors.toSet());
        var target = gateway.lookup(binding.targetKey(), active);
        check(target.items().keySet().containsAll(active), "下游单据不可完整查询");
        var result = new ArrayList<Allocation>();
        for (var row : records) {
            check(row.original() != null && binding.quantityFieldId().equals(row.sourceQuantityField()) && binding.targetKey().equals(row.targetKey())
                    && target.readable(row.targetEntry(), row.targetQuantityField()), "历史计量不完整或数量字段不可读");
            var item = row.billDeleted() ? null : target.items().get(row.targetId());
            String reason = row.billDeleted() ? "目标已删除" : row.rowDeleted() ? "明细已删除" : null;
            var occupied = reason == null ? row.quantity() : BigDecimal.ZERO;
            check(item == null || item.billStatus() != null, "目标未提供单据状态");
            boolean effective = item != null && ("C".equals(item.billStatus()) || "D".equals(item.billStatus()) || !item.awaitingApproval() && "B".equals(item.billStatus()));
            result.add(new Allocation(new Source(row.sourceId(), row.sourceRowId()), row.allocationId(), item == null ? null : row.targetId(), item == null ? null : item.number(), row.original(), occupied, effective ? occupied : BigDecimal.ZERO, reason));
        }
        return List.copyOf(result);
    }
}
