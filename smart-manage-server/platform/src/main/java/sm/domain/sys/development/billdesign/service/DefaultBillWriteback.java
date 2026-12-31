package sm.domain.sys.development.billdesign.service;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillWriteback;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.requireContext;

/** 反写只变更指定累计值，不经过普通编辑、保存插件或状态流转。 */
@Component
@RequiredArgsConstructor
class DefaultBillWriteback implements BillWriteback {
    private final BillRuntimeReader reader;
    private final BillTableStore tables;

    @Override
    public void requireAccess(String objectKey, int definitionVersion, long id) {
        requireContext(objectKey, definitionVersion);
        check(id > 0, "请提供有效的反写源单标识");
        var access = reader.request(objectKey, definitionVersion, "save");
        check(!access.model().hasMasterData(), "基础资料不能作为反写源单");
        tables.requireWriteAccess(access.model(), access.orgId(), access.userId(), id, false);
    }

    @Override
    public void accumulate(String objectKey, long id, Map<String, BigDecimal> deltas) {
        requireContext(objectKey);
        check(id > 0 && deltas != null, "请提供有效的源单标识和反写差额");
        // 老关联仍使用原先绑定的稳定标识，但资格、归属和权限始终以当前定义与操作者为准。
        var access = reader.access(objectKey, null, "save");
        var model = access.model();
        var eligible = BillAccumulators.eligible(model);
        deltas.keySet().forEach(access.fields()::requireWrite);
        check(eligible.containsAll(deltas.keySet()) && deltas.values().stream().allMatch(Objects::nonNull), "源单字段不存在或不允许累计反写");
        Map<Field, BigDecimal> changes = new LinkedHashMap<>();
        for (var field : model.entities().getFirst().fields()) {
            var delta = deltas.get(field.id());
            if (delta != null && delta.signum() != 0) {
                changes.put(field, delta);
            }
        }
        tables.accumulate(model, access.orgId(), access.userId(), id, changes);
    }
}
