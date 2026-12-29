package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 编辑选择只查询有效候选。列表筛选不具备编辑上下文，仅查询当前可见单据已经使用的值。 */
final class BillReferenceOptions {
    private final NamedParameterJdbcTemplate jdbc;
    private final BillObjectReferences objects;

    BillReferenceOptions(NamedParameterJdbcTemplate jdbc, BillObjectReferences objects) {
        this.jdbc = jdbc;
        this.objects = objects;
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
        var filter = list || field.rules() == null ? null : field.rules().filter();
        String expected = filter == null ? null : filter.value();
        if (filter != null && filter.fieldId() != null) {
            var input = form.getFilterValue();
            var dependency = BillFieldChecks.find(entity, filter.fieldId());
            check(input instanceof String && !BillValues.empty(input) && BillValues.valid(dependency, input), "请先填写引用过滤所需的字段");
            expected = BillReferenceSource.filterValue(dependency, (String) input);
        }
        var used = list ? new BillListQuery(model).usedIds(entity, field, orgId, userId) : null;
        if (form.getIds() != null) {
            check(form.getIds().size() <= BillFieldChecks.MAX_CHOICES && form.getIds().stream().allMatch(id -> id != null && id > 0), "引用回显标识无效或数量过多");
            if (form.getIds().isEmpty()) {
                return PageData.of(0L, form.getPageNum(), form.getPageSize(), List.of());
            }
            params.put("ids", form.getIds());
        }
        if (source.objectRef() != null) {
            var query = new BillReferenceQuery(form.getPageNum(), form.getPageSize(), keyword, form.getIds(),
                    filter == null ? null : filter.attribute(), filter == null ? null : filter.operator(), expected);
            var page = objects.page(source.objectRef(), query, used);
            var rows = page.records().stream().map(item -> new BillReferenceVO(item.id(), item.number(), item.name(), item.properties())).toList();
            return PageData.of(page.total(), form.getPageNum(), form.getPageSize(), rows);
        }
        String from = source.query(!list) + " WHERE (strpos(candidate.name,:keyword)>0 OR strpos(candidate.number,:keyword)>0)";
        if (list) {
            from += " AND candidate.id IN (" + named(used, params) + ")";
        } else if (filter != null) {
            params.put("expected", expected);
            from += BillReferenceSource.filter(filter, ":expected");
        }
        if (form.getIds() != null) {
            from += " AND candidate.id IN (:ids)";
        }
        long total = jdbc.queryForObject("SELECT count(*)" + from, params, Long.class);
        params.put("limit", form.getPageSize());
        params.put("offset", (form.getPageNum() - 1L) * form.getPageSize());
        var data = jdbc.query("SELECT candidate.id, candidate.number, candidate.name" + from + " ORDER BY candidate.number,candidate.id LIMIT :limit OFFSET :offset", params,
                (row, index) -> new BillReferenceVO(row.getLong(1), row.getString(2), row.getString(3)));
        return PageData.of(total, form.getPageNum(), form.getPageSize(), data);
    }

    private static String named(BillListQuery.UsedIds used, Map<String, Object> params) {
        var arguments = used.args();
        // 列表编译器生成位置参数，嵌入引用查询时保留逐项绑定，任何业务值都不写入 SQL。
        String[] segments = used.sql().split("\\?", -1);
        if (segments.length != arguments.size() + 1) {
            throw new IllegalStateException("列表范围查询绑定参数不完整");
        }
        var query = new StringBuilder(segments[0]);
        for (int index = 0; index < arguments.size(); index++) {
            params.put("scope" + index, arguments.get(index));
            query.append(":scope").append(index).append(segments[index + 1]);
        }
        return query.toString();
    }
}
