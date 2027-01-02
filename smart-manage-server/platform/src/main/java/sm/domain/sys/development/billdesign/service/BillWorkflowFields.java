package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.workflow.WorkflowBusiness.FieldHint;
import sm.system.workflow.WorkflowBusiness.FieldOption;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.InputKind;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 变量声明和提交值使用同一组业务键。多选字段在审批材料中保留，不把数组伪装成标量。 */
record BillWorkflowFields(Map<String, FieldType> head, Map<String, String> labels,
        Map<String, Map<String, FieldType>> details, Map<String, String> detailLabels, Map<String, FieldHint> hints) {
    private static final List<String> SYSTEM = List.of("billId", "billNumber", "bizDate");
    private static final FieldHint DATE = new FieldHint(InputKind.DATE, List.of());
    private static final FieldHint REFERENCE = new FieldHint(InputKind.REFERENCE, List.of());
    private static final FieldHint BOOLEAN = new FieldHint(InputKind.BOOLEAN,
            List.of(new FieldOption("true", "是", false), new FieldOption("false", "否", false)));

    static void validate(BillDefinitionForm model) {
        var names = new HashSet<>(SYSTEM);
        model.entities().getFirst().fields().forEach(field -> check(names.add(field.key()), "单头字段与流程系统变量重名：" + field.key()));
        model.entities().stream().skip(1).forEach(section -> check(names.add(section.key()), "分录与流程系统变量或单头字段重名：" + section.key()));
    }

    static BillWorkflowFields from(BillDefinitionForm model) {
        var head = new LinkedHashMap<String, FieldType>();
        var labels = new LinkedHashMap<String, String>();
        SYSTEM.forEach(key -> head.put(key, FieldType.TEXT));
        labels.put("billId", "单据ID");
        labels.put("billNumber", "单据编号");
        labels.put("bizDate", "业务日期");
        var hints = new LinkedHashMap<String, FieldHint>();
        hints.put("billId", REFERENCE);
        hints.put("bizDate", DATE);
        collect(model.entities().getFirst(), head, labels, hints, "");
        var details = new LinkedHashMap<String, Map<String, FieldType>>();
        var detailLabels = new LinkedHashMap<String, String>();
        for (var section : model.entities().subList(1, model.entities().size())) {
            var fields = new LinkedHashMap<String, FieldType>();
            collect(section, fields, detailLabels, hints, section.key() + ".");
            if (!fields.isEmpty()) {
                details.put(section.key(), fields);
                detailLabels.put(section.key(), section.name());
            }
        }
        return new BillWorkflowFields(head, labels, details, detailLabels, Map.copyOf(hints));
    }

    private static void collect(Section section, Map<String, FieldType> fields, Map<String, String> labels,
            Map<String, FieldHint> hints, String prefix) {
        for (var field : section.fields()) {
            if (Set.of("MULTI_ENUM", "MULTI_REFERENCE").contains(field.type())) {
                continue;
            }
            fields.put(field.key(), Set.of("INTEGER", "DECIMAL").contains(field.type()) ? FieldType.NUMBER : FieldType.TEXT);
            String path = prefix + field.key();
            labels.put(path, field.name());
            // 枚举只使用当前定义内的可见选项。引用不在流程目录展开任何业务数据。
            switch (field.type()) {
                case "DATE" -> hints.put(path, DATE);
                case "DATETIME" -> hints.put(path, new FieldHint(InputKind.DATETIME, List.of()));
                case "BOOLEAN" -> hints.put(path, BOOLEAN);
                case "ENUM" -> hints.put(path, new FieldHint(InputKind.ENUM, field.options().stream()
                        .map(item -> new FieldOption(item.value(), item.label(), Boolean.TRUE.equals(item.disabled()))).toList()));
                default -> {
                    if (BillReferenceSource.target(field) != null) {
                        hints.put(path, REFERENCE);
                    }
                }
            }
        }
    }

    Map<String, Object> variables(BillRecordVO record) {
        var values = project(head, record.values());
        values.put("billId", record.id().toString());
        values.put("billNumber", record.number());
        values.put("bizDate", record.bizDate().toString());
        details.forEach((key, fields) -> values.put(key, record.entries().get(key).stream()
                .map(row -> project(fields, row.values())).toList()));
        return values;
    }

    private static Map<String, Object> project(Map<String, FieldType> fields, Map<String, Object> values) {
        var result = new LinkedHashMap<String, Object>();
        fields.keySet().forEach(key -> {
            if (values.get(key) != null) {
                result.put(key, values.get(key).toString());
            }
        });
        return result;
    }
}
