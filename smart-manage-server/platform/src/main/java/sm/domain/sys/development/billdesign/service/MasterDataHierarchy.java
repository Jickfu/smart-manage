package sm.domain.sys.development.billdesign.service;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillListForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillTableFields.column;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;

/** 树节点隶属资料自身，分组资料通过已发布的引用字段指向另一棵树。 */
final class MasterDataHierarchy {
    private MasterDataHierarchy() {
    }

    static Field groupField(BillDefinitionForm model) {
        return BillFieldChecks.find(model.entities().getFirst(), model.masterData().groupFieldId());
    }

    /** 表别名仅由服务端查询计划传入。维护和引用共用节点范围，外层仍须叠加各自的数据范围。 */
    static String filter(BillDefinitionForm model, BillDefinitionForm groupModel, String alias, long orgId, long userId,
            BillListForm form, boolean maintenance, BillListProperties properties, List<Object> params) {
        Long treeNodeId = form.getTreeNodeId();
        if (treeNodeId == null) {
            return "";
        }
        check(treeNodeId > 0 && model.hasMasterData() && (model.masterData().tree() || model.masterData().grouped()), "该对象不支持此树节点筛选");
        boolean grouped = model.masterData().grouped();
        BillDefinitionForm tree = grouped ? groupModel : model;
        check(tree != null && tree.hasMasterData() && tree.masterData().tree(), "未找到分组资料的树形定义");
        // 不接受已不可见的旧节点，也不能跨过隐藏的中间层把独立展示的子树重新归到祖先下。
        String visible = new BillListQuery(tree, null, properties).visibleTreeNodes(orgId, userId, maintenance && !grouped, params);
        String field = alias + "." + (grouped ? column(groupField(model)) : "id");
        boolean includeNode = grouped || form.isIncludeNode();
        params.add(treeNodeId);
        if (!form.isIncludeChildren()) {
            return " AND " + (includeNode ? field : alias + ".parent_id") + " IN (SELECT id FROM (" + visible + ") visible WHERE id = ?)";
        }
        String exclude = "";
        if (!includeNode) {
            exclude = " WHERE id <> ?";
            params.add(treeNodeId);
        }
        return " AND " + field + " IN (WITH RECURSIVE visible AS NOT MATERIALIZED (" + visible + "),"
                + " branch AS (SELECT id FROM visible WHERE id = ? UNION SELECT child.id FROM visible child JOIN branch ON child.parent_id = branch.id)"
                + " SELECT id FROM branch" + exclude + ")";
    }

    static void lock(JdbcTemplate jdbc, BillDefinitionForm model, long orgId) {
        // 单行乐观锁无法阻止两个节点并发互设上级。移动、增补和启停共用同一棵树的事务锁。
        jdbc.queryForObject("SELECT pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))", Object.class,
                "master-data-tree:" + model.objectKey() + ":" + orgId);
    }

    static void checkParent(JdbcTemplate jdbc, BillDefinitionForm model, long orgId, Long id, Long parentId) {
        if (parentId == null) {
            return;
        }
        String name = table(model, model.entities().getFirst());
        String ancestors = "WITH RECURSIVE ancestors AS (SELECT id, parent_id FROM " + name + " WHERE id = ? AND org_id = ? AND enabled"
                + " UNION SELECT parent.id, parent.parent_id FROM " + name + " parent JOIN ancestors ON parent.id = ancestors.parent_id WHERE parent.org_id = ?) ";
        Boolean valid = jdbc.queryForObject(ancestors + "SELECT EXISTS (SELECT FROM ancestors) AND NOT EXISTS (SELECT FROM ancestors WHERE id = ?)",
                Boolean.class, parentId, orgId, orgId, id);
        check(Boolean.TRUE.equals(valid), "上级资料必须属于当前组织且已启用，不能选择自身或下级资料");
    }
}
