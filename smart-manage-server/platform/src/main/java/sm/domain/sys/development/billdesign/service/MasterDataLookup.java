package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 维护树按归属组织读取。作为分组来源时，分类本身也必须有引用权限，不继承项目维护权限。 */
final class MasterDataLookup {
    private final JdbcTemplate jdbc;
    private final BillRuntimeReader reader;
    private final BillObjectReferences objects;

    MasterDataLookup(JdbcTemplate jdbc, BillRuntimeReader reader, BillObjectReferences objects) {
        this.jdbc = jdbc;
        this.reader = reader;
        this.objects = objects;
    }

    static void requireName(BillRuntimeReader.Access access) {
        if (!new BillReferenceTarget(access).nameReadable()) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权读取资料名称");
        }
    }

    static BillTreeVO flat() {
        return new BillTreeVO("BILL", "FLAT", List.of(), List.of());
    }

    BillTreeVO view(BillRuntimeReader.Access access, boolean maintenance) {
        return view(access, maintenance, null);
    }

    BillTreeVO view(BillRuntimeReader.Access access, boolean maintenance, BillListQuery.UsedIds nodes) {
        var model = access.model();
        var spec = model.masterData();
        if (spec == null) {
            return flat();
        }
        var columns = new ArrayList<BillTreeVO.Column>();
        var head = model.entities().getFirst();
        for (String id : spec.lookupFields()) {
            if (!access.fields().readable(id)) {
                continue;
            }
            var field = BillFieldChecks.find(head, id);
            columns.add(new BillTreeVO.Column("field:" + field.id(), field.name(), field.type(), BillDescriptors.options(field)));
        }
        if (!spec.tree() && !spec.grouped()) {
            return new BillTreeVO("MASTER_DATA", spec.structure(), List.of(), columns);
        }
        BillRuntimeReader.Access tree;
        try {
            if (spec.grouped()) {
                access.fields().requireRead(spec.groupFieldId());
            }
            tree = spec.tree() ? access : group(model);
            requireName(tree);
        } catch (BizException denied) {
            // 分类引用权独立于项目的维护和使用权。无分类权限时仍可平铺访问项目，不返回任何分类路径。
            // 携带分类节点的实际查询始终由 group 单独鉴权。
            if (ResultEnum.PERMISSION_ERROR.getCode() == denied.getCode()) {
                return new BillTreeVO("MASTER_DATA", "FLAT", List.of(), columns);
            }
            throw denied;
        }
        var params = new ArrayList<>();
        var query = new BillListQuery(tree.model(), null, new BillListProperties(objects));
        // 仅在可见集合中向上追溯路径。若父级被固定条件过滤，子项独立展示，连父级标识也不返回。
        String visible = "WITH RECURSIVE visible AS (" + query.visibleTreeNodes(tree.orgId(), tree.userId(), maintenance && spec.tree(), params) + ")";
        String select = " SELECT item.id,parent.id AS parent_id,item.number,item.name,item.enabled FROM visible item"
                + " LEFT JOIN visible parent ON parent.id=item.parent_id";
        if (nodes != null) {
            visible += ", branch AS (SELECT id,parent_id FROM visible WHERE id IN (" + nodes.sql() + ")"
                    + " UNION SELECT parent.id,parent.parent_id FROM visible parent JOIN branch ON parent.id=branch.parent_id)";
            params.addAll(nodes.args());
            select += " WHERE item.id IN (SELECT id FROM branch)";
        }
        var rows = jdbc.query(visible + select + " ORDER BY item.number,item.id",
                (row, index) -> new BillTreeVO.Node(row.getLong("id"), row.getObject("parent_id", Long.class),
                        row.getString("number"), row.getString("name"), row.getBoolean("enabled")),
                params.toArray());
        return new BillTreeVO("MASTER_DATA", spec.structure(), rows, columns);
    }

    BillRuntimeReader.Access group(BillDefinitionForm model) {
        var field = MasterDataHierarchy.groupField(model);
        var ref = field.objectRef();
        var target = reader.access(ref.objectKey(), null, "reference");
        requireName(target);
        var definition = BillDescriptors.published(target.model(), target.version());
        MasterDataChecks.reference(model, field, definition);
        BillObjectRefChecks.validate(ref, definition);
        return target;
    }

    String restrict(BillReferenceTarget access, BillObjectRef ref, BillReferenceForm form, boolean history, List<Object> args) {
        var model = access.model();
        var spec = model.masterData();
        var node = form == null ? null : form.getTreeNodeId();
        if (spec == null) {
            check(node == null, "普通单据不能按资料节点过滤");
            return "";
        }
        StringBuilder sql = new StringBuilder();
        if (!history) {
            sql.append(" AND enabled");
            if (Boolean.TRUE.equals(ref.leafOnly())) {
                var table = BillTableFields.table(model, model.entities().getFirst());
                sql.append(" AND NOT EXISTS (SELECT 1 FROM ").append(table).append(" child WHERE child.parent_id=candidate.id)");
            }
        }
        if (node != null) {
            check(node > 0 && (spec.grouped() || spec.tree()), "请选择有效的资料节点");
            if (spec.grouped()) {
                access.fields().requireRead(spec.groupFieldId());
            }
            var groups = spec.grouped() ? group(model).model() : null;
            sql.append(MasterDataHierarchy.filter(model, groups, "candidate", access.orgId(), access.userId(), form, false, new BillListProperties(objects), args));
        }
        return sql.toString();
    }
}
