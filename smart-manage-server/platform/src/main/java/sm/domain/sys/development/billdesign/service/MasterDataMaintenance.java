package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;
import static sm.domain.sys.development.billdesign.service.BillTableFields.column;
import static sm.domain.sys.development.billdesign.service.BillTableFields.table;
import static sm.domain.sys.development.billdesign.service.MasterDataHierarchy.groupField;

/** 基础资料由归属组织协作维护。共享只影响引用范围，不改变启停和编辑权限。 */
@Component
@RequiredArgsConstructor
class MasterDataMaintenance {
    private final JdbcTemplate jdbc;
    private final BillDefinitionCodec codec;
    private final BillRuntimeReader reader;
    private final BillObjectReferences objects;
    private final BillTableStore tables;
    private final BillPlugins plugins;

    private record State(int version, boolean enabled, Long relatedId) {
    }

    BillDefinitionForm groupModel(BillDefinitionForm model) {
        return new MasterDataLookup(jdbc, reader).group(model).model();
    }

    void beforeSave(BillRuntimeReader.Access access, BillSaveForm form) {
        var model = access.model();
        if (model.masterData().tree()) {
            check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开基础资料");
            MasterDataHierarchy.lock(jdbc, model, access.orgId());
            MasterDataHierarchy.checkParent(jdbc, model, access.orgId(), form.id(), form.parentId());
        }
    }

    static Long requireState(JdbcTemplate jdbc, BillDefinitionForm model, long orgId, long id, Integer version, boolean expectedEnabled) {
        check(version != null, "缺少基础资料版本");
        var spec = model.masterData();
        String related = spec.tree() ? "parent_id" : spec.grouped() ? column(groupField(model)) : "NULL::bigint";
        String sql = "SELECT version, enabled, " + related + " FROM " + table(model, model.entities().getFirst()) + " WHERE org_id = ? AND id = ? FOR UPDATE";
        var records = jdbc.query(sql, (row, index) -> new State(row.getInt(1), row.getBoolean(2), row.getObject(3, Long.class)), orgId, id);
        if (records.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料不存在或不属于当前组织");
        }
        State state = records.getFirst();
        current(state.version() == version);
        check(state.enabled() == expectedEnabled, expectedEnabled ? "基础资料已停用" : "基础资料已启用");
        return state.relatedId();
    }

    void setEnabled(BillRuntimeReader.Access access, MasterDataStateForm form, boolean enabled) {
        var model = access.model();
        long orgId = access.orgId();
        check(model.hasMasterData() && form.id() != null, "请提供基础资料标识");
        check(Long.valueOf(orgId).equals(form.expectedOrgId()), "当前组织已切换，请重新打开基础资料");
        var spec = model.masterData();
        if (spec.tree()) {
            MasterDataHierarchy.lock(jdbc, model, orgId);
        }
        Long related = requireState(jdbc, model, orgId, form.id(), form.version(), !enabled);
        String name = table(model, model.entities().getFirst());
        if (spec.tree()) {
            if (enabled) {
                MasterDataHierarchy.checkParent(jdbc, model, orgId, form.id(), related);
            } else {
                checkUnused(access, form.id());
            }
        } else if (enabled && spec.grouped()) {
            // 启用和保存共用候选校验与共享行锁，分类的停用事务必须等到这次启用结束。
            var query = new BillReferenceQuery(1, 1, "", List.of(related), null, null, null);
            var result = objects.page(groupField(model).objectRef(), query, null, null, BillReferenceQuery.Purpose.VALIDATE);
            check(!result.records().isEmpty(), "所属分组已停用或不可用，不能启用");
        }
        // 启停事件只接收行锁内的已存字段，不能从客户端传值或通过写前事件改动业务字段。
        String operation = enabled ? "enable" : "disable";
        plugins.validate(model);
        boolean bound = model.plugins().stream().anyMatch(item -> item.enabled() && item.event().startsWith(operation + "."));
        Map<String, Object> values = bound ? tables.detail(model, orgId, access.userId(), form.id()).values() : Map.of();
        plugins.invoke(model, access.version(), operation + ".validate", form.id(), orgId, access.userId(), values);
        current(jdbc.update("UPDATE " + name + " SET enabled = ?, update_user = ?, update_time = LOCALTIMESTAMP, version = version + 1"
                + " WHERE org_id = ? AND id = ? AND version = ? AND enabled = ?", enabled, access.userId(), orgId, form.id(), form.version(), !enabled) == 1);
        plugins.invoke(model, access.version(), operation + ".afterWrite", form.id(), orgId, access.userId(), values);
    }

    private record Usage(String key, long count, boolean visible) {
    }

    private void checkUnused(BillRuntimeReader.Access access, long id) {
        // 持有分类行排他锁后读取所有已发布的分组关系。全局分类还可能被其他组织或已停用应用的数据使用。
        var definitions = jdbc.queryForList("""
                SELECT release.definition FROM t_sys_bill_design design
                  JOIN t_sys_bill_release release ON release.design_id=design.id AND release.published_version=design.published_version
                 WHERE release.definition::jsonb #>> '{definition,masterData,structure}'='GROUPED'
                   AND EXISTS (SELECT FROM jsonb_array_elements(release.definition::jsonb #> '{definition,entities,0,fields}') field
                                WHERE field->>'id'=release.definition::jsonb #>> '{definition,masterData,groupFieldId}'
                                  AND field #>> '{objectRef,objectKey}'=?)
                """, String.class, access.model().objectKey());
        var sources = new ArrayList<BillDefinitionForm>();
        sources.add(access.model());
        definitions.forEach(definition -> sources.add(codec.read(definition)));
        var args = new ArrayList<Object>();
        var checks = new ArrayList<String>();
        for (var model : sources) {
            var head = model.entities().getFirst();
            String relation = model.masterData().tree() ? "parent_id" : column(groupField(model));
            args.add(model.objectKey());
            // 阻断按全部启用行判断，只有组织、列表固定条件和权限都覆盖全部占用时才显示数量。
            String visible;
            if (model.listView() == null || model.listView().fixedFilters().isEmpty()) {
                visible = "org_id = ?";
                args.add(access.orgId());
            } else {
                visible = "id IN (" + new BillListQuery(model).visibleOwnerIds(head, access.orgId(), access.userId(), args) + ")";
            }
            checks.add("SELECT ?::text, count(*), bool_and(" + visible + ") FROM " + table(model, head)
                    + " WHERE enabled AND " + relation + " = ? HAVING count(*) > 0");
            args.add(id);
        }
        var usage = jdbc.query(String.join(" UNION ALL ", checks),
                (row, index) -> new Usage(row.getString(1), row.getLong(2), row.getBoolean(3)), args.toArray());
        if (usage.isEmpty()) {
            return;
        }
        var grouped = new HashSet<String>();
        long children = 0;
        long members = 0;
        for (var item : usage) {
            check(item.visible(), "该分组仍有下级资料或项目占用，不能停用");
            if (item.key().equals(access.model().objectKey())) {
                children = item.count();
            } else {
                grouped.add(item.key());
                members += item.count();
            }
        }
        check(reader.canReadLists(access, grouped), "该分组仍有下级资料或项目占用，不能停用");
        String childCount = children == 0 ? "" : children + " 条已启用的下级资料";
        String memberCount = members == 0 ? "" : members + " 条已启用的分组资料";
        throw new BizException(ResultEnum.PARAM_ERROR, "存在 " + childCount + (children > 0 && members > 0 ? "和 " : "") + memberCount + "，不能停用");
    }
}
