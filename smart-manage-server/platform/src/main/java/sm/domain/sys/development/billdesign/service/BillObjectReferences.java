package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.exception.NotPermissionException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery.Purpose;
import sm.domain.sys.development.billdesign.contract.CodeReferenceNumbers;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 候选、回显和写入校验均按目标单据的当前授权读取，不继承来源单据的权限或设计权限。 */
@Component
@RequiredArgsConstructor
class BillObjectReferences {
    private final CodeBillCatalog codeBills;
    private final BillDesignMapper mapper;
    private final BillRuntimeReader reader;
    private final JdbcTemplate jdbc;
    private final UserDataScopeReader scopes;

    BillListQuery listQuery(BillDefinitionForm model) {
        return listQuery(model, new BillListProperties(this));
    }

    BillListQuery listQuery(BillDefinitionForm model, BillListProperties properties) {
        return new BillListQuery(model, scopes, properties);
    }

    boolean codeObject(BillObjectRef ref) {
        return codeBills.contains(ref.objectKey());
    }

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query) {
        return page(ref, query, null);
    }

    boolean masterData(BillObjectRef ref) {
        return codeBills.contains(ref.objectKey()) ? codeTarget(ref.objectKey()).masterData() != null : target(ref).model().hasMasterData();
    }

    Map<Long, BillReferencePage.Item> selectionProperties(BillReferenceSource source, long orgId, List<Long> ids, boolean writing) {
        var result = new HashMap<Long, BillReferencePage.Item>();
        if (source.objectRef() != null) {
            var query = new BillReferenceQuery(1, ids.size(), null, ids, null, null, null);
            for (var item : page(source.objectRef(), query, null, null, writing ? Purpose.VALIDATE : Purpose.SELECT).records()) {
                result.put(item.id(), item);
            }
        } else {
            var args = new HashMap<>(source.params(orgId));
            args.put("ids", ids);
            new NamedParameterJdbcTemplate(jdbc).query("SELECT candidate.id,candidate.number,candidate.name" + source.query(true) + " WHERE candidate.id IN (:ids)", args, row -> {
                long id = row.getLong(1);
                result.put(id, new BillReferencePage.Item(id, row.getString(2), row.getString(3), Map.of()));
            });
        }
        return result;
    }

    /** 按业务编码批量解析引用。复用可见范围、有效状态和末级限制，跨组织同码歧义不得任选一条。 */
    Map<String, String> numberIds(BillDefinitionForm.Field field, long orgId, Set<String> numbers) {
        var source = BillReferenceSource.of(field);
        if (source.objectRef() != null) {
            return numberIds(source.objectRef(), numbers);
        }
        var values = new LinkedHashMap<String, String>();
        if (!numbers.isEmpty()) {
            var params = new HashMap<>(source.params(orgId));
            params.put("numbers", numbers);
            new NamedParameterJdbcTemplate(jdbc).query("SELECT candidate.number,candidate.id" + source.query(true) + " WHERE candidate.number IN (:numbers)",
                    params, row -> {
                        BillChecks.check(values.put(row.getString(1), row.getString(2)) == null, "存在多个相同编码的引用，请核对：" + field.name());
                    });
        }
        return values;
    }

    private Map<String, String> numberIds(BillObjectRef ref, Set<String> numbers) {
        var values = new LinkedHashMap<String, String>();
        if (codeBills.contains(ref.objectKey())) {
            var target = codeTarget(ref.objectKey());
            BillObjectRefChecks.validate(ref, target);
            var provider = target.masterData() == null ? codeBills.references(ref.objectKey()) : codeBills.masterProvider(ref.objectKey());
            if (!(provider instanceof CodeReferenceNumbers resolver)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "引用对象尚未开放批量编码匹配：" + target.name());
            }
            resolver.resolveNumbers(ref, Set.copyOf(numbers)).forEach((number, id) -> values.put(number, id.toString()));
        } else if (!numbers.isEmpty()) {
            var plan = candidates(target(ref), ref, new BillReferenceQuery(1, 1, "", null, null, null, null), null, null, Purpose.SELECT);
            var args = new ArrayList<>(plan.args());
            args.add(new SqlArrayValue("varchar", numbers.toArray()));
            jdbc.query("SELECT number, min(id)" + plan.source() + " AND number = ANY(?) GROUP BY number HAVING count(*) = 1",
                    row -> {
                        values.put(row.getString(1), row.getString(2));
                    }, args.toArray());
        }
        return values;
    }

    BillTreeVO tree(BillRuntimeReader.Access access, BillTreeForm form) {
        var lookup = new MasterDataLookup(jdbc, reader, this);
        if (form.fieldId() == null) {
            check(access.model().hasMasterData(), "该对象没有资料树");
            return lookup.view(access, true);
        }
        var scope = BillReferenceOptions.scope(this, access.model(), form.fieldId(), Boolean.TRUE.equals(form.list()), form.filterValue(), access.orgId(), access.userId());
        var ref = scope.source().objectRef();
        check(ref != null, "请选择业务对象引用");
        if (codeBills.contains(ref.objectKey())) {
            var target = codeTarget(ref.objectKey());
            BillObjectRefChecks.validate(ref, target);
            if (target.masterData() == null) {
                return MasterDataLookup.flat();
            }
            var columns = target.fields().stream().filter(item -> target.masterData().lookupFields().contains(item.id()))
                    .map(item -> new BillTreeVO.Column("field:" + item.id(), item.name(), item.type(), item.options())).toList();
            return new BillTreeVO(target.objectKind(), target.masterData().structure(), List.of(), columns);
        }
        var target = target(ref);
        var model = target.model();
        var spec = model.masterData();
        boolean restricted = scope.used() != null || scope.filter() != null || scope.predicate() != null || Boolean.TRUE.equals(ref.leafOnly());
        if (!restricted || spec == null || !spec.tree() && !spec.grouped()) {
            return lookup.view(target, false);
        }
        // 有条件时从右侧候选反查所需节点。无条件的分组视图仍保留暂时没有成员的分类。
        var plan = candidates(new BillReferenceTarget(target), ref, scope.query(1, 1, null, null), scope.used(), null, Purpose.SELECT, scope.predicate());
        String group = spec.tree() ? "id" : BillTableFields.column(MasterDataHierarchy.groupField(model));
        if (spec.grouped() && !target.fields().readable(spec.groupFieldId())) {
            return lookup.view(target, false);
        }
        var nodes = new BillListQuery.UsedIds("SELECT candidate." + group + plan.source(), plan.args());
        return lookup.view(target, false, nodes);
    }

    BillRuntimeReader.Access target(BillObjectRef ref) {
        var access = reader.access(ref.objectKey(), null, "reference");
        BillObjectRefChecks.validate(ref, BillDescriptors.published(access.model(), access.version()));
        if (!new BillReferenceTarget(access).displayReadable(ref)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取引用显示名称");
        }
        return access;
    }

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used) {
        return page(ref, query, used, null, Purpose.SELECT);
    }

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used, BillReferenceForm form, Purpose purpose) {
        return page(ref, query, used, form, purpose, null);
    }

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used, BillReferenceForm form, Purpose purpose, SelectionPredicate predicate) {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("业务对象引用查询需要在可写事务中锁定发布版本");
        }
        check(query.pageNum() > 0 && query.pageSize() > 0 && query.pageSize() <= 1000, "引用查询分页参数无效");
        check(query.keyword().length() <= 255 && !query.keyword().contains("\0"), "引用搜索内容过长或包含无效字符");
        if (query.attribute() != null) {
            check(supports(ref, query.attribute()) && query.expected() != null && !query.expected().contains("\0")
                    && query.operator() != null && Set.of("EQ", "PREFIX", "CONTAINS").contains(query.operator()), "引用过滤属性或条件无效");
        } else {
            check(query.expected() == null && query.operator() == null, "请选择引用过滤属性");
        }
        String key = ref.objectKey();
        if (codeBills.contains(key)) {
            var target = codeTarget(key);
            BillObjectRefChecks.validate(ref, target);
            check(form == null || form.getTreeNodeId() == null, "标准资料或单据不支持树节点");
            try {
                var scoped = used == null ? query : restrictToUsed(query, used);
                if (target.masterData() == null) {
                    return matchingPage(scoped, predicate, request -> codeBills.references(key).references(ref, request));
                }
                // 选择页额外展示提供方声明的列。业务读取始终以消费字段公开的属性为限。
                var projected = ref;
                if (form != null) {
                    var properties = target.fields().stream().filter(field -> target.masterData().lookupFields().contains(field.id()))
                            .map(field -> new BillObjectRef.Property("field:" + field.id(), field.name(), field.type())).toList();
                    projected = new BillObjectRef(key, ref.version(), ref.nameFieldId(), properties);
                }
                var columns = projected;
                return matchingPage(scoped, predicate, request -> codeBills.masterProvider(key).references(columns, request, purpose));
            } catch (NotPermissionException denied) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问引用的单据");
            }
        }
        // 代码模块可使用连字符等设计器不支持的编码。移除模块后按目标不存在处理，历史单据仍可回显原标识。
        if (!BillChecks.designKey(key)) {
            throw new BizException(ResultEnum.NOT_FOUND, "引用的代码单据不可用");
        }
        // 布局发布不影响既有引用。锁定当前版本，再按稳定标识逐项核对所需字段。
        return published(target(ref), ref, query, used, form, purpose, predicate);
    }

    /** 代码模块自己完成权限查询。仅在授权候选可完整取回时执行复杂条件，绝不在截断的页面上过滤。 */
    private static BillReferencePage matchingPage(BillReferenceQuery query, SelectionPredicate predicate, java.util.function.Function<BillReferenceQuery, BillReferencePage> read) {
        if (predicate == null) {
            return read.apply(query);
        }
        var page = read.apply(new BillReferenceQuery(1, 1000, query.keyword(), query.ids(), null, null, null));
        check(page.total() <= page.records().size(), "候选过多，请输入更精确的关键词后再查询");
        var matches = page.records().stream().filter(item -> predicate.test(key -> {
            check(!key.startsWith("field:") || item.properties().containsKey(key), "无权使用引用过滤属性");
            return item.value(key);
        })).toList();
        return new BillReferencePage(matches.size(), matches.stream().skip((query.pageNum() - 1L) * query.pageSize()).limit(query.pageSize()).toList());
    }

    /** 代码单据自行实现授权查询，只向所属模块传递去重后的可见 ID，不传递平台查询或访问其表。 */
    private BillReferenceQuery restrictToUsed(BillReferenceQuery query, BillListQuery.UsedIds used) {
        String selected = "SELECT DISTINCT used.id FROM (" + used.sql() + ") used(id) WHERE used.id IS NOT NULL";
        var args = new ArrayList<>(used.args());
        if (query.ids() != null) {
            selected += " AND used.id = ANY(?)";
            args.add(new SqlArrayValue("int8", query.ids().toArray()));
        }
        var ids = jdbc.queryForList(selected, Long.class, args.toArray());
        return new BillReferenceQuery(query.pageNum(), query.pageSize(), query.keyword(), ids, query.attribute(), query.operator(), query.expected());
    }

    private BillDescriptor codeTarget(String key) {
        BillWorkflowIdentity.requireInteractive();
        if (!mapper.codeAvailable(key)) {
            throw new BizException(ResultEnum.NOT_FOUND, "引用的代码对象不可用");
        }
        var target = codeBills.find(key).orElseThrow();
        if (!target.operations().contains(BillDescriptor.Operation.REFERENCE)) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "该对象未开放引用");
        }
        return target;
    }

    private static boolean supports(BillObjectRef ref, String attribute) {
        return Set.of("id", "number", "name").contains(attribute)
                || ref.properties().stream().anyMatch(property -> property.id().equals(attribute));
    }

    private record Candidates(String source, List<Object> args, String name, Map<String, String> columns) {
    }

    /** 只检查有无可选资料。没有同行输入时仅能检查基础集合，不能以空值替代用户的条件。 */
    boolean hasCandidate(BillReferenceTarget target, BillObjectRef ref, Filter fixed) {
        return hasCandidate(target, ref, fixed, null);
    }

    boolean hasCandidate(BillReferenceTarget target, BillObjectRef ref, Filter fixed, SelectionPredicate predicate) {
        check(target.model().hasMasterData(), "请选择已发布的基础资料");
        var query = new BillReferenceQuery(1, 1, "", null, fixed == null ? null : fixed.attribute(),
                fixed == null ? null : fixed.operator(), fixed == null ? null : fixed.value());
        var plan = candidates(target, ref, query, null, null, Purpose.SELECT, predicate);
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1" + plan.source() + ")", Boolean.class, plan.args().toArray()));
    }

    private Candidates candidates(BillRuntimeReader.Access access, BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used, BillReferenceForm form, Purpose purpose) {
        return candidates(new BillReferenceTarget(access), ref, query, used, form, purpose, null);
    }

    private Candidates candidates(BillReferenceTarget access, BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used, BillReferenceForm form, Purpose purpose, SelectionPredicate predicate) {
        var model = access.model();
        var head = model.entities().getFirst();
        var args = new ArrayList<>();
        // 列表可能按分录展开。用半连接限定可见单头，保留固定筛选又不会重复计算候选。
        String visible = listQuery(model).visibleReferenceIds(access.orgId(), access.userId(), args);
        String source = " FROM " + BillTableFields.table(model, head) + " candidate WHERE id IN (" + visible + ")";
        boolean history = purpose == Purpose.HISTORY || purpose == Purpose.RETAIN;
        source += new MasterDataLookup(jdbc, reader, this).restrict(access, ref, form, history, args);
        if (used != null) {
            // 来源和目标均由发布模型管理，直接在数据库内求交集，避免逐页传输全量历史引用。
            source += " AND id IN (" + used.sql() + ")";
            args.addAll(used.args());
        }
        if (query.ids() != null) {
            source += " AND id = ANY(?)";
            args.add(new SqlArrayValue("int8", query.ids().toArray()));
        }
        String name = displayName(model, ref);
        if (!query.keyword().isEmpty()) {
            source += " AND (strpos(number, ?) > 0 OR strpos(" + name + ", ?) > 0)";
            args.add(query.keyword());
            args.add(query.keyword());
        }
        Map<String, String> columns = new LinkedHashMap<>();
        for (var property : ref.properties()) {
            if (!access.propertyReadable(property.id())) {
                continue;
            }
            columns.put(property.id(), switch (property.id()) {
                case "bizDate" -> "to_char(biz_date, 'YYYY-MM-DD')";
                case "billStatus" -> "CAST(bill_status AS text)";
                default -> propertyText(head, property.id().substring("field:".length()));
            });
        }
        if (model.hasMasterData() && form != null) {
            // 额外展示列仅用于选择界面，不能混进下推或脚本使用的业务属性。
            for (String id : model.masterData().lookupFields()) {
                if (access.fields().readable(id)) {
                    columns.computeIfAbsent("field:" + id, ignored -> propertyText(head, id));
                }
            }
        }
        if (query.attribute() != null) {
            String expression = switch (query.attribute()) {
                case "id" -> "id::text";
                case "number" -> "number";
                case "name" -> name;
                default -> columns.get(query.attribute());
            };
            if (expression == null) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权使用该引用属性过滤");
            }
            source += switch (query.operator()) {
                case "EQ" -> " AND " + expression + " = ?";
                case "PREFIX" -> " AND starts_with(" + expression + ", ?)";
                case "CONTAINS" -> " AND strpos(" + expression + ", ?) > 0";
                default -> throw new IllegalArgumentException("未知的引用比较方式");
            };
            args.add(query.expected());
        }
        if (predicate != null) {
            source += " AND " + predicate.sql(attribute -> switch (attribute) {
                case "id" -> "candidate.id";
                case "number" -> "candidate.number";
                case "name" -> name;
                default -> columns.get(attribute);
            }, value -> {
                args.add(value);
                return "?";
            });
        }
        return new Candidates(source, args, name, columns);
    }

    private BillReferencePage published(BillRuntimeReader.Access access, BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used, BillReferenceForm form, Purpose purpose, SelectionPredicate predicate) {
        var model = access.model();
        var plan = candidates(new BillReferenceTarget(access), ref, query, used, form, purpose, predicate);
        var args = plan.args();
        var source = plan.source();
        var name = plan.name();
        var columns = plan.columns();
        boolean batch = query.coversIds();
        long total = batch ? 0 : jdbc.queryForObject("SELECT count(*)" + source, Long.class, args.toArray());
        boolean history = model.hasMasterData() && purpose == Purpose.HISTORY;
        var projection = new ArrayList<>(List.of("id", "number", "CAST(" + name + " AS text) AS ref_name"));
        projection.addAll(columns.values());
        if (history) {
            projection.add("NOT enabled");
        }
        args.add(query.pageSize());
        args.add((query.pageNum() - 1L) * query.pageSize());
        // 外层 FROM 只有候选表。权限与范围条件保留在 WHERE 子查询中，写入时只锁定目标资料，与停用互斥。
        String lock = model.hasMasterData() && (purpose == Purpose.VALIDATE || purpose == Purpose.RETAIN) ? " FOR SHARE" : "";
        var records = jdbc.query("SELECT " + String.join(", ", projection) + source + " ORDER BY number, id LIMIT ? OFFSET ?" + lock, (result, index) -> {
            var values = new LinkedHashMap<String, String>();
            int position = 4;
            for (String id : columns.keySet()) {
                values.put(id, result.getString(position++));
            }
            return new BillReferencePage.Item(result.getLong(1), result.getString(2), result.getString(3), values, history && result.getBoolean(position));
        }, args.toArray());
        return new BillReferencePage(batch ? records.size() : total, records);
    }

    static String displayName(BillDefinitionForm model, BillObjectRef ref) {
        if (model.hasMasterData()) {
            return "name";
        }
        return ref.nameFieldId() == null ? "number" : "coalesce(nullif(" + propertyText(model.entities().getFirst(), ref.nameFieldId()) + ", ''), number)";
    }

    /** 选择列、过滤和携带共享文本协议，避免数据库 DateStyle 影响日期格式或省略整分时的秒。 */
    private static String propertyText(Section head, String id) {
        var field = BillFieldChecks.find(head, id);
        String column = BillTableFields.column(field);
        return switch (field.type()) {
            case "DATE" -> "to_char(" + column + ", 'YYYY-MM-DD')";
            case "DATETIME" -> "to_char(" + column + ", 'YYYY-MM-DD HH24:MI:SS')";
            default -> "CAST(" + column + " AS text)";
        };
    }
}
