package sm.domain.sys.base.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.base.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.base.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.base.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.base.billdesign.model.form.BillSaveForm;
import sm.domain.sys.base.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.base.billdesign.model.vo.BillReferenceVO;
import sm.system.response.PageData;

import static sm.domain.sys.base.billdesign.service.BillChecks.check;

/** 按引用提供方批量校验和回显，只处理当前用户已通过归属检查的单据。 */
@Component
class BillReferences {
    private static final int BATCH_SIZE = 1000;
    private final NamedParameterJdbcTemplate jdbc;
    private final BillReferenceOptions options;

    BillReferences(JdbcTemplate jdbc) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.options = new BillReferenceOptions(this.jdbc);
    }

    void checkCategories(BillDefinitionForm model) {
        var categories = model.entities().stream().flatMap(item -> item.fields().stream()).filter(field -> "BASIC".equals(BillReferenceSource.target(field))).map(Field::category).collect(Collectors.toSet());
        if (!categories.isEmpty()) {
            check(jdbc.queryForList("SELECT number FROM t_sys_basic_data_category WHERE enabled AND number IN (:numbers)", Map.of("numbers", categories), String.class).size() == categories.size(), "存在未启用或无效的基础资料分类");
        }
    }

    PageData<BillReferenceVO> options(BillDefinitionForm model, BillReferenceForm form, long orgId, long userId) {
        return options.page(model, form, orgId, userId);
    }

    private record Selection(BillReferenceSource source, Filter filter) {
    }

    private record Match(long id, String expected) {
    }

    void validate(BillDefinitionForm model, BillSaveForm form, long orgId, BillRecordVO retained) {
        Map<Selection, Set<Match>> selections = new HashMap<>();
        collect(model.entities().getFirst(), form.values(), retained == null ? null : retained.values(), selections);
        for (var entity : model.entities().subList(1, model.entities().size())) {
            Map<Long, Map<String, Object>> previous = new HashMap<>();
            if (retained != null) {
                retained.entries().get(entity.key()).forEach(row -> previous.put(row.id(), row.values()));
            }
            for (var row : form.entries().get(entity.key())) {
                collect(entity, row.values(), previous.get(row.id()), selections);
            }
        }
        selections.forEach((selection, matches) -> batches(matches, batch -> validate(selection, batch, orgId)));
    }

    private static void collect(Section entity, Map<String, Object> values, Map<String, Object> previous, Map<Selection, Set<Match>> selections) {
        for (var field : entity.fields()) {
            Object value = values.get(field.key());
            if (BillReferenceSource.target(field) == null || BillValues.empty(value)) {
                continue;
            }
            var filter = field.rules() == null ? null : field.rules().filter();
            String key = filter != null && filter.fieldId() != null ? BillFieldChecks.find(entity, filter.fieldId()).key() : null;
            String expected = key != null ? (String) values.get(key) : filter == null ? null : filter.value();
            var selection = new Selection(BillReferenceSource.of(field), filter);
            // 仅允许原行原联动条件下暂存既有项。新行、替换值、改变上游字段及提交都需重新验证。
            var retained = previous == null || key != null && !Objects.equals(expected, previous.get(key)) ? Set.<Long>of() : new HashSet<>(ids(previous.get(field.key())));
            for (long id : ids(value)) {
                if (!retained.contains(id)) {
                    check(filter == null || !BillValues.empty(expected), field.name() + "缺少引用过滤所需的字段");
                    selections.computeIfAbsent(selection, ignored -> new HashSet<>()).add(new Match(id, expected));
                }
            }
        }
    }

    private void validate(Selection selection, List<Match> matches, long orgId) {
        var params = new HashMap<>(selection.source().params(orgId));
        String sql = "SELECT count(*)" + selection.source().query(true);
        if (selection.filter() == null) {
            params.put("ids", matches.stream().map(Match::id).toList());
            sql += " WHERE candidate.id IN (:ids)";
        } else {
            // 相同记录在不同分录上可能有不同过滤值，保留每一对条件，不能先合并成两个独立的 IN。
            var pairs = new StringJoiner(",");
            for (int index = 0; index < matches.size(); index++) {
                params.put("id" + index, matches.get(index).id());
                params.put("value" + index, matches.get(index).expected());
                pairs.add("(:id" + index + ",:value" + index + ")");
            }
            sql += " JOIN (VALUES " + pairs + ") requested(id, expected) ON candidate.id=requested.id" + BillReferenceSource.filter(selection.filter(), "requested.expected");
        }
        check(jdbc.queryForObject(sql, params, Long.class) == matches.size(), "引用已停用、已失效或超出选择范围");
    }

    List<BillRecordVO> decorate(BillDefinitionForm model, List<BillRecordVO> documents, long orgId) {
        Map<BillReferenceSource, Set<Long>> keys = new HashMap<>();
        Map<String, Section> entities = model.entities().stream().collect(Collectors.toMap(Section::key, entity -> entity));
        for (var doc : documents) {
            references(entities.get("head"), doc.values(), keys);
            doc.entries().forEach((key, rows) -> rows.forEach(row -> references(entities.get(key), row.values(), keys)));
        }
        if (keys.isEmpty()) {
            return documents;
        }
        Map<BillReferenceSource, Map<Long, BillReferenceVO>> names = new HashMap<>();
        keys.forEach((source, lookup) -> {
            var dictionary = new HashMap<Long, BillReferenceVO>();
            var params = new HashMap<>(source.params(orgId));
            batches(lookup, batch -> {
                params.put("keys", batch);
                jdbc.query("SELECT candidate.id,candidate.number,candidate.name" + source.query(false) + " WHERE candidate.id IN (:keys)", params, row -> {
                    long id = row.getLong(1);
                    dictionary.put(id, new BillReferenceVO(id, row.getString(2), row.getString(3)));
                });
            });
            names.put(source, dictionary);
        });
        return documents.stream().map(doc -> {
            var rows = new HashMap<String, List<BillRecordVO.Row>>();
            doc.entries().forEach((key, items) -> rows.put(key, items.stream().map(row -> new BillRecordVO.Row(row.id(), row.values(), labels(entities.get(key), row.values(), names))).toList()));
            return new BillRecordVO(doc.id(), doc.version(), doc.number(), doc.bizDate(), doc.billStatus(), doc.values(), rows, labels(entities.get("head"), doc.values(), names));
        }).toList();
    }

    private static void references(Section entity, Map<String, Object> values, Map<BillReferenceSource, Set<Long>> keys) {
        for (var field : entity.fields()) {
            Object value = values.get(field.key());
            if (BillReferenceSource.target(field) != null && !BillValues.empty(value)) {
                keys.computeIfAbsent(BillReferenceSource.of(field), ignored -> new HashSet<>()).addAll(ids(value));
            }
        }
    }

    private static Map<String, String> labels(Section entity, Map<String, Object> values, Map<BillReferenceSource, Map<Long, BillReferenceVO>> names) {
        Map<String, String> labels = new HashMap<>();
        for (var field : entity.fields()) {
            var value = values.get(field.key());
            if (BillReferenceSource.target(field) == null || BillValues.empty(value)) {
                continue;
            }
            var dictionary = names.get(BillReferenceSource.of(field));
            String display = field.rules() == null ? "name" : Objects.requireNonNullElse(field.rules().display(), "name");
            var name = new StringJoiner("、");
            var number = new StringJoiner("、");
            var title = new StringJoiner("、");
            for (long id : ids(value)) {
                var item = dictionary.get(id);
                String text = item == null ? "引用已失效" : switch (display) {
                    case "number" -> item.number();
                    case "both" -> item.number() + " · " + item.name();
                    default -> item.name();
                };
                name.add(item == null ? text : item.name());
                number.add(item == null ? text : item.number());
                title.add(text);
                if (BillFieldChecks.multiple(field)) {
                    labels.put(field.key() + "." + id, text);
                    labels.put(field.key() + "." + id + ".name", item == null ? text : item.name());
                    labels.put(field.key() + "." + id + ".number", item == null ? text : item.number());
                }
            }
            labels.put(field.key(), title.toString());
            labels.put(field.key() + ".name", name.toString());
            labels.put(field.key() + ".number", number.toString());
        }
        return labels;
    }

    private static List<Long> ids(Object value) {
        if (value == null) {
            return List.of();
        }
        return value instanceof List<?> items ? items.stream().map(item -> Long.valueOf((String) item)).toList() : List.of(Long.valueOf((String) value));
    }

    private static <Item> void batches(Set<Item> values, Consumer<List<Item>> consumer) {
        var items = new ArrayList<>(values);
        for (int start = 0; start < items.size(); start += BATCH_SIZE) {
            consumer.accept(items.subList(start, Math.min(start + BATCH_SIZE, items.size())));
        }
    }
}
