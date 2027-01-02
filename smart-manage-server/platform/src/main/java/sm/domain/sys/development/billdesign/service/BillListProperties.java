package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.springframework.jdbc.support.SqlArrayValue;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery.Purpose;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 一次查询内按来源行的引用 ID 匹配可读属性。否定与空值判断也只在授权目标集合中执行。 */
final class BillListProperties {
    private static final int CODE_LIMIT = 1000;
    private final BillObjectReferences objects;
    private final Set<String> resolving = new HashSet<>();
    private final Map<BillObjectRef, BillReferenceTarget> targets = new HashMap<>();
    private final Map<BillObjectRef, BillReferencePage> codePages = new HashMap<>();
    private int predicates;

    BillListProperties(BillObjectReferences objects) {
        this.objects = objects;
    }

    String match(BillListFields.Source source, String expression, String property, Function<String, String> predicate, List<Object> params) {
        check(source.queryable(), "多选引用属性不能用于查询");
        // 固定条件可继续引用其他对象，控制递归展开的深度与总量，不能遇到循环时跳过授权条件。
        check(++predicates <= 256, "引用查询过于复杂，请简化固定条件");
        var ref = source.field().objectRef();
        String target;
        if (ref == null) {
            var builtin = BillReferenceSource.of(source.field());
            String table = builtin.query(false);
            if ("BASIC".equals(builtin.type())) {
                table = table.replace(":category", "?");
                params.add(builtin.category());
            }
            target = "SELECT candidate.id" + table + "WHERE " + predicate.apply("name".equals(property) ? "candidate.name" : "candidate.number");
        } else if (objects.codeObject(ref)) {
            target = code(ref, property, source.type(), predicate, params);
        } else {
            target = published(ref, property, predicate, params);
        }
        return expression + " IN (" + target + ")";
    }

    private String published(BillObjectRef ref, String property, Function<String, String> predicate, List<Object> params) {
        check(resolving.size() < 8 && resolving.add(ref.objectKey()), "引用对象的列表固定条件存在循环或超过八层");
        try {
            // 同一查询的快捷、固定与表头条件共享当前目标版本和授权结果，不能跨用户或跨查询缓存。
            var access = targets.computeIfAbsent(ref, key -> new BillReferenceTarget(objects.target(key)));
            if (!access.propertyReadable(property)) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权按该引用属性筛选");
            }
            var model = access.model();
            var head = model.entities().getFirst();
            var value = switch (property) {
                case "name" -> BillObjectReferences.displayName(model, ref);
                case "number" -> "number";
                case "bizDate" -> "biz_date";
                case "billStatus" -> "bill_status::text";
                default -> BillTableFields.column(BillFieldChecks.find(head, property.substring("field:".length())));
            };
            // 与历史回显相同，停用资料仍按当前的引用权、组织范围和固定条件判断。
            var allowed = objects.listQuery(model, this).visibleReferenceIds(access.orgId(), access.userId(), params);
            return "SELECT id FROM " + BillTableFields.table(model, head) + " WHERE id IN (" + allowed + ") AND " + predicate.apply(value);
        } finally {
            resolving.remove(ref.objectKey());
        }
    }

    /** 代码模块只提供按授权投影的数据。受限集合转成参数表，复用同一类型比较，不传递跨模块 SQL。 */
    private String code(BillObjectRef ref, String property, String type, Function<String, String> predicate, List<Object> params) {
        var page = codePages.computeIfAbsent(ref, key -> objects.page(key,
                new BillReferenceQuery(1, CODE_LIMIT, null, null, null, null, null), null, null, Purpose.HISTORY));
        check(page.total() == page.records().size() && page.total() <= CODE_LIMIT, "代码对象的授权记录超过引用属性查询上限，请改用引用字段筛选");
        var ids = new ArrayList<Long>();
        var values = new ArrayList<String>();
        for (var item : page.records()) {
            if (!"number".equals(property) && !"name".equals(property) && !item.properties().containsKey(property)) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权按该引用属性筛选");
            }
            ids.add(item.id());
            values.add(item.value(property));
        }
        String cast = switch (type) {
            case "INTEGER", "DECIMAL" -> "numeric";
            case "DATE" -> "date";
            case "DATETIME" -> "timestamp";
            case "BOOLEAN" -> "boolean";
            default -> "text";
        };
        params.add(new SqlArrayValue("int8", ids.toArray()));
        params.add(new SqlArrayValue("text", values.toArray()));
        return "SELECT id FROM unnest(?::bigint[],?::text[]) AS candidate(id,attribute) WHERE " + predicate.apply("candidate.attribute::" + cast);
    }
}
