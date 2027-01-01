package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import sm.domain.sys.development.billdesign.contract.BillStatistics.Spec;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.system.bill.StandardBillStatus.AUDITED;
import static sm.system.bill.StandardBillStatus.SAVED;
import static sm.system.bill.StandardBillStatus.SUBMITTED;

/** 查询和投用检查共同解析单头指标。只返回已核对的字段定义，不读取记录或切换会话。 */
record BillStatisticChecks(Field metric, Set<String> statuses) {
    static BillStatisticChecks resolve(BillDefinitionForm model, Spec spec) {
        check(!model.hasMasterData(), "报表仅支持设计单据");
        var allowed = model.workflowEnabled() ? Set.of(SAVED.getValue(), SUBMITTED.getValue(), AUDITED.getValue()) : Set.of(SAVED.getValue(), SUBMITTED.getValue());
        check(allowed.containsAll(spec.statuses()) && new HashSet<>(spec.statuses()).size() == spec.statuses().size(), "报表单据状态无效");
        check("MONTH".equals(spec.grouping()) || "STATUS".equals(spec.grouping()), "请选择按状态或业务月份分组");
        if (spec.fieldId() == null) {
            check(spec.fieldType() == null && spec.scale() == null, "计数指标不能指定字段类型或小数位");
            return new BillStatisticChecks(null, allowed);
        }
        var field = model.entities().getFirst().fields().stream().filter(item -> item.id().equals(spec.fieldId())).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "合计字段不是当前单头字段"));
        check(field.type().equals(spec.fieldType()) && switch (field.type()) {
            case "INTEGER" -> spec.scale() == null || spec.scale() == 0;
            case "DECIMAL" -> Objects.requireNonNullElse(field.scale(), 2).equals(spec.scale());
            default -> false;
        }, "请核对单头合计字段的数值类型和小数位");
        return new BillStatisticChecks(field, allowed);
    }
}
