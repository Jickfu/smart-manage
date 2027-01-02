package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 按引用提供方批量校验和回显，只处理当前用户已通过归属检查的单据。 */
@Component
class BillReferences {
    private static final int BATCH_SIZE = 1000;
    private final NamedParameterJdbcTemplate jdbc;
    private final BillReferenceOptions options;
    private final BillObjectReferences objects;

    BillReferences(JdbcTemplate jdbc, BillObjectReferences objects) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
        this.objects = objects;
        this.options = new BillReferenceOptions(this.jdbc, objects);
    }

    void checkCategories(BillDefinitionForm model, boolean lock) {
        var categories = model.entities().stream().flatMap(item -> item.fields().stream()).filter(field -> "BASIC".equals(BillReferenceSource.target(field))).map(Field::category).collect(Collectors.toSet());
        if (!categories.isEmpty()) {
            var missing = new TreeSet<>(categories);
            String sql = "SELECT number FROM t_sys_basic_data_category WHERE enabled AND number IN (:numbers) ORDER BY number";
            missing.removeAll(jdbc.queryForList(sql + (lock ? " FOR SHARE" : ""), Map.of("numbers", categories), String.class));
            check(missing.isEmpty(), "存在未启用或无效的基础资料分类：" + String.join("、", missing));
        }
    }

    BillTreeVO tree(BillRuntimeReader.Access access, BillTreeForm form) {
        return objects.tree(access, form);
    }

    PageData<BillReferenceVO> options(BillDefinitionForm model, BillReferenceForm form, long orgId, long userId) {
        return options.page(model, form, orgId, userId);
    }

    private record Selection(BillReferenceSource source, Filter filter, boolean retained) {
    }

    private record Match(long id, String expected, SelectionPredicate predicate) {
    }

    void validate(BillDefinitionForm model, BillSaveForm form, long orgId, BillRecordVO retained) {
        validate(model, form, orgId, retained, null, null);
    }

    /** 新单回显直接来自通过范围核验的同一批候选，避免再次查询时引用已变更或撤权。 */
    Projection validateDraft(BillDefinitionForm model, BillSaveForm form, long orgId) {
        return resolve(model, form, orgId, null);
    }

    /** 引用属性计算只读取明确依赖的字段。保留的停用引用不能作为当前可用属性进入业务规则。 */
    Projection resolve(BillDefinitionForm model, BillSaveForm form, long orgId, Set<String> fields) {
        var entities = model.entities().stream().collect(Collectors.toMap(Section::key, entity -> entity));
        var projection = new Projection(entities, new HashMap<>());
        validate(model, form, orgId, null, projection, fields);
        return projection;
    }

    private void validate(BillDefinitionForm model, BillSaveForm form, long orgId, BillRecordVO retained, Projection projection, Set<String> fields) {
        var selections = new Selections();
        var inputs = new Inputs(model, form, retained, new SelectionAttributes(objects, orgId, true));
        collect(model.entities().getFirst(), form.values(), retained == null ? null : retained.values(), selections, fields, inputs);
        for (var entity : model.entities().subList(1, model.entities().size())) {
            Map<Long, Map<String, Object>> previous = new HashMap<>();
            if (retained != null) {
                retained.entries().get(entity.key()).forEach(row -> previous.put(row.id(), row.values()));
            }
            for (var row : form.entries().get(entity.key())) {
                collect(entity, row.values(), previous.get(row.id()), selections, fields, inputs);
            }
        }
        selections.validate((selection, batch) -> {
            var dictionary = projection == null ? null : projection.names().computeIfAbsent(selection.source(), ignored -> new HashMap<>());
            return selection.source().objectRef() == null
                    ? allowed(jdbc, selection, batch, orgId, dictionary)
                    : allowedObjects(selection, batch, dictionary);
        }, () -> new BizException(ResultEnum.PARAM_ERROR, "引用已停用、已失效或超出选择范围"));
    }

    private boolean allowedObjects(Selection selection, List<Match> batch, Map<Long, BillReferenceVO> dictionary) {
        var ids = batch.stream().map(Match::id).distinct().toList();
        var query = new BillReferenceQuery(1, ids.size(), null, ids, null, null, null);
        var purpose = selection.retained() ? BillReferenceQuery.Purpose.RETAIN : BillReferenceQuery.Purpose.VALIDATE;
        var targets = objects.page(selection.source().objectRef(), query, null, null, purpose).records().stream()
                .collect(Collectors.toMap(item -> item.id(), item -> item));
        var filter = selection.filter();
        for (var match : batch) {
            var item = targets.get(match.id());
            // 同一张目标单据在不同分录可能对应不同条件，必须逐对复核。
            if (item == null || filter != null && !BillReferenceQuery.matches(item.value(filter.attribute()), filter.operator(), match.expected())) {
                return false;
            }
            if (match.predicate() != null && !match.predicate().test(key -> {
                check(!key.startsWith("field:") || item.properties().containsKey(key), "无权读取引用过滤属性");
                return item.value(key);
            })) {
                return false;
            }
            if (dictionary != null) {
                dictionary.put(item.id(), new BillReferenceVO(item.id(), item.number(), item.name(), item.properties()));
            }
        }
        return true;
    }

    private record Inputs(BillDefinitionForm model, BillSaveForm form, BillRecordVO retained, SelectionAttributes attributes) {
        List<Long> ids(Section section, Field source) {
            if ("head".equals(section.key()) || !section.fields().contains(source)) {
                return List.of(Long.valueOf(form.values().get(source.key()).toString()));
            }
            return form.entries().get(section.key()).stream().map(row -> row.values().get(source.key()))
                    .filter(value -> !BillValues.empty(value)).map(value -> Long.valueOf(value.toString())).distinct().toList();
        }
    }

    private static void collect(Section entity, Map<String, Object> values, Map<String, Object> previous, Selections selections, Set<String> fields, Inputs inputs) {
        for (var field : entity.fields()) {
            if (fields != null && !fields.contains(field.id())) {
                continue;
            }
            if (BillReferenceSource.target(field) == null || BillValues.empty(values.get(field.key()))) {
                continue;
            }
            var filter = field.rules() == null ? null : field.rules().filter();
            SelectionPredicate predicate = null;
            var original = previous;
            if (field.rules() != null && field.rules().selection() != null) {
                var plan = new BillSelectionPlan(inputs.model(), entity, field);
                var context = plan.context(inputs.form().values(), values);
                var bound = plan.bind(context::get, (source, property) -> inputs.attributes().read(source, context.get(source.id()), property, () -> inputs.ids(entity, source)));
                predicate = bound.predicate();
                // 无外部取值快照时不能借原行保留停用项，按新选执行完整检查。
                if (previous != null && (bound.readsCurrentProperty() || !context.equals(plan.context(inputs.retained().values(), previous)))) {
                    original = null;
                }
            }
            check(selections.add(entity, field, filter, values, original, predicate), field.name() + "缺少引用过滤所需的字段");
        }
    }

    /** 同一组织的引用按提供方和条件批量核验。命令提交与发布预检共用取值、去重和候选范围。 */
    static final class Selections {
        private final Map<Selection, Set<Match>> selections = new HashMap<>();

        boolean add(Section entity, Field field, Filter filter, Map<String, Object> values, Map<String, Object> previous) {
            return add(entity, field, filter, values, previous, null);
        }

        private boolean add(Section entity, Field field, Filter filter, Map<String, Object> values, Map<String, Object> previous, SelectionPredicate predicate) {
            Field dependency = filter != null && filter.fieldId() != null ? BillFieldChecks.find(entity, filter.fieldId()) : null;
            String expected = dependency != null ? BillReferenceSource.filterValue(dependency, (String) values.get(dependency.key())) : filter == null ? null : filter.value();
            var source = BillReferenceSource.of(field);
            // 仅允许原行原联动条件下暂存既有项。新行、替换值、改变上游字段及提交都需重新验证。
            // 业务对象的授权可以独立撤销，即便原样暂存也要复核目标单据的可读范围。
            var retained = previous == null || dependency != null && !Objects.equals(expected, previous.get(dependency.key())) ? Set.<Long>of() : new HashSet<>(ids(previous.get(field.key())));
            for (long id : ids(values.get(field.key()))) {
                boolean existing = retained.contains(id);
                if (existing && field.objectRef() == null) {
                    continue;
                }
                if (filter != null && BillValues.empty(expected)) {
                    return false;
                }
                var selection = new Selection(source, filter, existing);
                selections.computeIfAbsent(selection, ignored -> new HashSet<>()).add(new Match(id, expected, predicate));
            }
            return true;
        }

        void validate(NamedParameterJdbcTemplate jdbc, long orgId, Supplier<BizException> conflict) {
            validate((selection, batch) -> allowed(jdbc, selection, batch, orgId, null), conflict);
        }

        private void validate(BiPredicate<Selection, List<Match>> permitted, Supplier<BizException> conflict) {
            selections.forEach((selection, matches) -> batches(matches, batch -> {
                if (!permitted.test(selection, batch)) {
                    throw conflict.get();
                }
            }));
        }
    }

    private static boolean allowed(NamedParameterJdbcTemplate jdbc, Selection selection, List<Match> matches, long orgId, Map<Long, BillReferenceVO> dictionary) {
        var params = new HashMap<>(selection.source().params(orgId));
        String sql = selection.source().query(true);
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
        if (matches.stream().anyMatch(match -> match.predicate() != null)) {
            // 一个标识可被不同条件使用，按标识去重查询，逐对核对实际属性。
            var items = jdbc.query("SELECT candidate.id,candidate.number,candidate.name" + sql, params,
                    (row, index) -> new BillReferenceVO(row.getLong(1), row.getString(2), row.getString(3))).stream()
                    .collect(Collectors.toMap(BillReferenceVO::id, item -> item));
            for (var match : matches) {
                var item = items.get(match.id());
                if (item == null || match.predicate() != null && !match.predicate().test(item::value)) {
                    return false;
                }
            }
            if (dictionary != null) {
                dictionary.putAll(items);
            }
            return true;
        }
        if (dictionary == null) {
            return jdbc.queryForObject("SELECT count(*)" + sql, params, Long.class) == matches.size();
        }
        var records = jdbc.query("SELECT candidate.id,candidate.number,candidate.name" + sql, params,
                (row, index) -> new BillReferenceVO(row.getLong(1), row.getString(2), row.getString(3)));
        if (records.size() != matches.size()) {
            return false;
        }
        records.forEach(item -> dictionary.put(item.id(), item));
        return true;
    }

    /** 一次读取只查询已授权单据中实际存储的引用，历史回显允许停用项。新写入仍须走选择范围校验。 */
    Projection history(BillDefinitionForm model, List<BillRecordVO> documents, long orgId) {
        return project(model, documents, orgId, BillReferenceQuery.Purpose.HISTORY);
    }

    /** 下推和试算只能取当前可用属性，历史界面的停用后缀不能进入业务字段。 */
    Projection business(BillDefinitionForm model, BillRecordVO document, long orgId, boolean locked) {
        return project(model, List.of(document), orgId, locked ? BillReferenceQuery.Purpose.VALIDATE : BillReferenceQuery.Purpose.SELECT);
    }

    private Projection project(BillDefinitionForm model, List<BillRecordVO> documents, long orgId, BillReferenceQuery.Purpose purpose) {
        Map<BillReferenceSource, Set<Long>> keys = new HashMap<>();
        Map<String, Section> entities = model.entities().stream().collect(Collectors.toMap(Section::key, entity -> entity));
        for (var doc : documents) {
            references(entities.get("head"), doc.values(), keys);
            doc.entries().forEach((key, rows) -> rows.forEach(row -> references(entities.get(key), row.values(), keys)));
        }
        Map<BillReferenceSource, Map<Long, BillReferenceVO>> names = new HashMap<>();
        keys.forEach((source, lookup) -> {
            var dictionary = new HashMap<Long, BillReferenceVO>();
            var params = new HashMap<>(source.params(orgId));
            batches(lookup, batch -> {
                if (source.objectRef() != null) {
                    try {
                        var query = new BillReferenceQuery(1, batch.size(), null, batch, null, null, null);
                        for (var item : objects.page(source.objectRef(), query, null, null, purpose).records()) {
                            dictionary.put(item.id(), new BillReferenceVO(item.id(), item.number(), item.name(), item.properties(), item.disabled()));
                        }
                    } catch (BizException failure) {
                        // 历史单据仍可访问，但不再有权读取的目标不能泄露名称或属性。
                        if (!Set.of(ResultEnum.NOT_FOUND.getCode(), ResultEnum.PERMISSION_ERROR.getCode(), ResultEnum.DATA_CONFLICT.getCode()).contains(failure.getCode())) {
                            throw failure;
                        }
                    }
                    return;
                }
                params.put("keys", batch);
                jdbc.query("SELECT candidate.id,candidate.number,candidate.name" + source.query(false) + " WHERE candidate.id IN (:keys)", params, row -> {
                    long id = row.getLong(1);
                    dictionary.put(id, new BillReferenceVO(id, row.getString(2), row.getString(3)));
                });
            });
            names.put(source, dictionary);
        });
        return new Projection(entities, names);
    }

    record Projection(Map<String, Section> entities, Map<BillReferenceSource, Map<Long, BillReferenceVO>> names) {
        String property(Field field, Object value, String property) {
            if (BillValues.empty(value)) {
                return null;
            }
            var reference = names.getOrDefault(BillReferenceSource.of(field), Map.of()).get(Long.valueOf((String) value));
            check(reference != null, "引用属性超出选择范围：" + field.name());
            if (property.startsWith("field:") && !reference.properties().containsKey(property)) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取该引用属性");
            }
            return reference.value(property);
        }

        BillDocument.Data data(String entityKey, Map<String, Object> values) {
            var properties = new LinkedHashMap<String, List<BillDocument.Reference>>();
            for (var field : entities.get(entityKey).fields()) {
                Object value = values.get(field.key());
                if (BillReferenceSource.target(field) == null || BillValues.empty(value)) {
                    continue;
                }
                var dictionary = names.get(BillReferenceSource.of(field));
                // 多选按已保存的 ID 顺序逐个解析。引用被移除后仍保留原 ID，不将界面提示当作业务属性。
                properties.put(field.key(), ids(value).stream().map(id -> {
                    var item = dictionary.get(id);
                    return item == null ? new BillDocument.Reference(id, null, null) : new BillDocument.Reference(id, item.number(), item.name(), item.properties());
                }).toList());
            }
            return new BillDocument.Data(values, properties);
        }
    }

    List<BillRecordVO> decorate(BillDefinitionForm model, List<BillRecordVO> documents, long orgId) {
        var history = history(model, documents, orgId);
        var entities = history.entities();
        var names = history.names();
        if (names.isEmpty()) {
            return documents;
        }
        return documents.stream().map(doc -> {
            var rows = new HashMap<String, List<BillRecordVO.Row>>();
            doc.entries().forEach((key, items) -> rows.put(key, items.stream().map(row -> new BillRecordVO.Row(row.id(), row.values(), labels(entities.get(key), row.values(), names), row.parentRowId())).toList()));
            return doc.withLabels(rows, labels(entities.get("head"), doc.values(), names));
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
            var extra = new LinkedHashMap<String, StringJoiner>();
            if (field.objectRef() != null) {
                field.objectRef().properties().forEach(property -> extra.put(property.id(), new StringJoiner("、")));
            }
            var title = new StringJoiner("、");
            for (long id : ids(value)) {
                var item = dictionary.get(id);
                String text = item == null ? "引用已失效" : switch (display) {
                    case "number" -> item.number();
                    case "both" -> Objects.equals(item.number(), item.name()) ? item.name() : item.number() + " · " + item.name();
                    default -> item.name();
                };
                name.add(item == null ? text : item.name());
                number.add(item == null ? text : item.number());
                // 停用标识独立于显示方式。编码、名称及引用属性保持原值，避免带出和计算混入提示文字。
                boolean disabled = item != null && item.disabled();
                if (disabled) {
                    String key = BillFieldChecks.multiple(field) ? field.key() + "." + id : field.key();
                    labels.put(key + ".disabled", "true");
                }
                String displayText = disabled ? text + "（已停用）" : text;
                title.add(displayText);
                extra.forEach((property, valuesJoiner) -> {
                    String propertyValue = item == null ? text : Objects.requireNonNullElse(item.properties().get(property), "");
                    valuesJoiner.add(propertyValue);
                    if (BillFieldChecks.multiple(field)) {
                        labels.put(field.key() + "." + id + "." + property, propertyValue);
                    }
                });
                if (BillFieldChecks.multiple(field)) {
                    labels.put(field.key() + "." + id, displayText);
                    labels.put(field.key() + "." + id + ".name", item == null ? text : item.name());
                    labels.put(field.key() + "." + id + ".number", item == null ? text : item.number());
                }
            }
            labels.put(field.key(), title.toString());
            labels.put(field.key() + ".name", name.toString());
            labels.put(field.key() + ".number", number.toString());
            extra.forEach((property, valuesJoiner) -> labels.put(field.key() + "." + property, valuesJoiner.toString()));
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
