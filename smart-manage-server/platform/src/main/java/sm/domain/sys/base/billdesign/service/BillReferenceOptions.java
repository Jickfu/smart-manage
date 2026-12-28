package sm.domain.sys.base.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.base.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.base.billdesign.model.vo.BillReferenceVO;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

import static sm.domain.sys.base.billdesign.service.BillChecks.check;
import static sm.domain.sys.base.billdesign.service.BillTableFields.table;

/** 编辑选择只查询有效候选。列表筛选不具备编辑上下文，仅查询当前可见单据已经使用的值。 */
final class BillReferenceOptions {
    private final NamedParameterJdbcTemplate jdbc;

    BillReferenceOptions(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    PageData<BillReferenceVO> page(BillDefinitionForm model, BillReferenceForm form, long orgId, long userId) {
        var entity = model.entities().stream().filter(item -> item.fields().stream().anyMatch(field -> field.id().equals(form.getFieldId()))).findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.PARAM_ERROR, "引用字段不存在"));
        var field = BillFieldChecks.find(entity, form.getFieldId());
        var source = BillReferenceSource.of(field);
        var params = new HashMap<>(source.params(orgId));
        boolean list = "LIST".equals(form.getScope());
        check(list || form.getScope() == null, "引用查询场景无效");
        String keyword = Objects.requireNonNullElse(form.getKeyword(), "").strip();
        check(keyword.length() <= 255 && !keyword.contains("\0"), "搜索内容过长或包含无效字符");
        params.put("keyword", keyword);
        String from = source.query(!list) + " WHERE (strpos(candidate.name,:keyword)>0 OR strpos(candidate.number,:keyword)>0)";
        if (list) {
            from += visible(model, entity, field, orgId, userId, params);
        } else if (field.rules() != null && field.rules().filter() != null) {
            var filter = field.rules().filter();
            Object expected = filter.value();
            if (filter.fieldId() != null) {
                expected = form.getFilterValue();
                check(expected instanceof String && !BillValues.empty(expected) && BillValues.valid(BillFieldChecks.find(entity, filter.fieldId()), expected), "请先填写引用过滤所需的字段");
            }
            params.put("expected", expected);
            from += BillReferenceSource.filter(filter, ":expected");
        }
        if (form.getIds() != null) {
            check(form.getIds().size() <= BillFieldChecks.MAX_CHOICES && form.getIds().stream().allMatch(id -> id != null && id > 0), "引用回显标识无效或数量过多");
            if (form.getIds().isEmpty()) {
                return PageData.of(0L, form.getPageNum(), form.getPageSize(), List.of());
            }
            from += " AND candidate.id IN (:ids)";
            params.put("ids", form.getIds());
        }
        long total = jdbc.queryForObject("SELECT count(*)" + from, params, Long.class);
        params.put("limit", form.getPageSize());
        params.put("offset", (form.getPageNum() - 1L) * form.getPageSize());
        var data = jdbc.query("SELECT candidate.id, candidate.number, candidate.name" + from + " ORDER BY candidate.number,candidate.id LIMIT :limit OFFSET :offset", params,
                (row, index) -> new BillReferenceVO(row.getLong(1), row.getString(2), row.getString(3)));
        return PageData.of(total, form.getPageNum(), form.getPageSize(), data);
    }

    private static String visible(BillDefinitionForm model, Section entity, Field field, long orgId, long userId, Map<String, Object> params) {
        var view = model.listView();
        check(view != null && (view.common() != null && view.common().contains(field.id()) || view.advanced() != null && view.advanced().contains(field.id())), "该引用字段未开放列表筛选");
        var arguments = new ArrayList<>();
        String visible = new BillListQuery(model).visibleOwnerIds(entity, orgId, userId, arguments);
        // 列表编译器生成位置参数，嵌入引用查询时保留逐项绑定，任何业务值都不写入 SQL。
        String[] segments = visible.split("\\?", -1);
        if (segments.length != arguments.size() + 1) {
            throw new IllegalStateException("列表范围查询绑定参数不完整");
        }
        var query = new StringBuilder(segments[0]);
        for (int index = 0; index < arguments.size(); index++) {
            params.put("scope" + index, arguments.get(index));
            query.append(":scope").append(index).append(segments[index + 1]);
        }
        String tableName = table(model, entity);
        String source = tableName + " owner";
        String key = "owner." + (entity == model.entities().getFirst() || entity.id().equals(view.detailId()) ? "id" : "parent_id");
        String projection;
        if (BillTableFields.relation(field)) {
            source += " JOIN " + BillTableFields.relationTable(tableName) + " ref ON ref.owner_id=owner.id AND ref.field_id=:field";
            params.put("field", field.id());
            projection = "ref.target_id";
        } else {
            projection = "owner." + BillTableFields.column(field);
        }
        return " AND candidate.id IN (SELECT " + projection + " FROM " + source + " WHERE " + key + " IN (" + query + "))";
    }
}
