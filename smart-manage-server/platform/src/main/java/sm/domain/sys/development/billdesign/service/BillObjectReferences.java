package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.exception.NotPermissionException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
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

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query) {
        return page(ref, query, null);
    }

    BillReferencePage page(BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used) {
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
            BillWorkflowIdentity.requireInteractive();
            if (!mapper.codeAvailable(key)) {
                throw new BizException(ResultEnum.NOT_FOUND, "引用的代码单据不可用");
            }
            // 提供方可收回引用能力。历史读取按撤权处理，不因设计参数错误而中断整张单据的回显。
            var provider = codeBills.references(key);
            BillObjectRefChecks.validate(ref, codeBills.find(key).orElseThrow());
            try {
                return provider.references(ref, used == null ? query : restrictToUsed(query, used));
            } catch (NotPermissionException denied) {
                throw new BizException(ResultEnum.PERMISSION_ERROR, "无权访问引用的单据");
            }
        }
        // 代码模块可使用连字符等设计器不支持的编码。移除模块后按目标不存在处理，历史单据仍可回显原标识。
        if (!BillChecks.designKey(key)) {
            throw new BizException(ResultEnum.NOT_FOUND, "引用的代码单据不可用");
        }
        // 布局发布不影响既有引用。锁定当前版本，再按稳定标识逐项核对所需字段。
        var access = reader.access(key, null, "detail");
        BillObjectRefChecks.validate(ref, BillDescriptors.published(access.model(), access.version()));
        return published(access, ref, query, used);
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

    private static boolean supports(BillObjectRef ref, String attribute) {
        return Set.of("id", "number", "name").contains(attribute)
                || ref.properties().stream().anyMatch(property -> property.id().equals(attribute));
    }

    private BillReferencePage published(BillRuntimeReader.Access access, BillObjectRef ref, BillReferenceQuery query, BillListQuery.UsedIds used) {
        var model = access.model();
        var head = model.entities().getFirst();
        var args = new ArrayList<>();
        // 列表可能按分录展开。用半连接限定可见单头，保留固定筛选又不会重复计算候选。
        String visible = new BillListQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), args);
        String source = " FROM " + BillTableFields.table(model, head) + " WHERE id IN (" + visible + ")";
        if (used != null) {
            // 来源和目标均由发布模型管理，直接在数据库内求交集，避免逐页传输全量历史引用。
            source += " AND id IN (" + used.sql() + ")";
            args.addAll(used.args());
        }
        if (query.ids() != null) {
            source += " AND id = ANY(?)";
            args.add(new SqlArrayValue("int8", query.ids().toArray()));
        }
        String name = ref.nameFieldId() == null ? "number" : "coalesce(nullif(" + field(head, ref.nameFieldId()) + ", ''), number)";
        if (!query.keyword().isEmpty()) {
            source += " AND (strpos(number, ?) > 0 OR strpos(" + name + ", ?) > 0)";
            args.add(query.keyword());
            args.add(query.keyword());
        }
        Map<String, String> columns = new LinkedHashMap<>();
        for (var property : ref.properties()) {
            columns.put(property.id(), switch (property.id()) {
                case "bizDate" -> "to_char(biz_date, 'YYYY-MM-DD')";
                case "billStatus" -> "CAST(bill_status AS text)";
                default -> {
                    String raw = field(head, property.id().substring("field:".length()));
                    // 以同一个文本表达式处理过滤与回显，保留小数精度，布尔值使用 true/false。
                    yield "DATE".equals(property.type()) ? "to_char(" + raw + ", 'YYYY-MM-DD')" : "CAST(" + raw + " AS text)";
                }
            });
        }
        if (query.attribute() != null) {
            String expression = switch (query.attribute()) {
                case "id" -> "id::text";
                case "number" -> "number";
                case "name" -> name;
                default -> columns.get(query.attribute());
            };
            source += switch (query.operator()) {
                case "EQ" -> " AND " + expression + " = ?";
                case "PREFIX" -> " AND starts_with(" + expression + ", ?)";
                case "CONTAINS" -> " AND strpos(" + expression + ", ?) > 0";
                default -> throw new IllegalArgumentException("未知的引用比较方式");
            };
            args.add(query.expected());
        }
        boolean batch = query.coversIds();
        long total = batch ? 0 : jdbc.queryForObject("SELECT count(*)" + source, Long.class, args.toArray());
        var projection = new ArrayList<>(List.of("id", "number", name + " AS ref_name"));
        projection.addAll(columns.values());
        args.add(query.pageSize());
        args.add((query.pageNum() - 1L) * query.pageSize());
        var records = jdbc.query("SELECT " + String.join(", ", projection) + source + " ORDER BY number, id LIMIT ? OFFSET ?", (result, index) -> {
            var values = new LinkedHashMap<String, String>();
            int position = 4;
            for (String id : columns.keySet()) {
                values.put(id, result.getString(position++));
            }
            return new BillReferencePage.Item(result.getLong(1), result.getString(2), result.getString(3), values);
        }, args.toArray());
        return new BillReferencePage(batch ? records.size() : total, records);
    }

    private static String field(Section head, String id) {
        return BillTableFields.column(BillFieldChecks.find(head, id));
    }
}
