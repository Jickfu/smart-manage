package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillWorkflowServices.Approval;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillRuntimeReader.Access;
import sm.system.workflow.WorkflowBusiness.Outcome;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 只保存最近一轮的受信绑定，历史材料和参与授权由工作流统一持有。 */
@Component
@RequiredArgsConstructor
class BillApprovalStore {
    private final JdbcTemplate jdbc;
    private final BillTableStore tables;
    private final BillDesignMapper designs;

    /** 只读预检列出占用并继续分析下游。正式发布在锁定设计行后重新查询并阻断。 */
    List<String> publicationIssues(BillDefinitionForm installed, BillDefinitionForm next) {
        String key = installed.objectKey();
        var issues = new ArrayList<String>();
        if (installed.workflowEnabled()) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT FROM t_sys_bill_approval WHERE object_key=? AND outcome IS NULL)
                    """, Boolean.class, key))) {
                issues.add("当前单据仍有审批中的实例，请在审批结束后再发布新版本");
            }
            if (!next.workflowEnabled() && Boolean.TRUE.equals(jdbc.queryForObject(
                    "SELECT EXISTS (SELECT FROM t_sys_bill_approval WHERE object_key=?)", Boolean.class, key))) {
                issues.add("已有审批记录的单据不能关闭提交审批");
            }
        }
        if (Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT FROM t_sys_bill_approval_target WHERE target_key=?)
                """, Boolean.class, key))) {
            issues.add("当前单据是审批中转换服务的目标，请在相关审批结束后再发布新版本");
        }
        return List.copyOf(issues);
    }

    void protectTarget(String key, long id, BillDescriptor target) {
        BillChecks.requireContext(key);
        check(target != null && "METADATA".equals(target.definitionSource()), "未找到流程服务所需的目标单据定义");
        // 在本轮实例写入前占用目标。锁与发布互斥；同一目标可被多个节点或规则重复声明。
        check(Integer.valueOf(target.version()).equals(designs.lockPublishedVersion(target.objectKey())), "转换目标单据已变更，请核对规则及流程的发布版本");
        jdbc.update("""
                INSERT INTO t_sys_bill_approval_target (object_key,bill_id,target_key)
                VALUES (?,?,?) ON CONFLICT DO NOTHING
                """, key, id, target.objectKey());
    }

    void bind(Access access, long id, long instanceId) {
        current(jdbc.update("""
                INSERT INTO t_sys_bill_approval (object_key,bill_id,instance_id,org_id,applicant_id,definition_version)
                VALUES (?,?,?,?,?,?)
                ON CONFLICT (object_key,bill_id) DO UPDATE SET instance_id=excluded.instance_id,
                  definition_version=excluded.definition_version, outcome=NULL, create_time=LOCALTIMESTAMP
                WHERE t_sys_bill_approval.outcome IS NOT NULL AND t_sys_bill_approval.org_id=excluded.org_id
                  AND t_sys_bill_approval.applicant_id=excluded.applicant_id
                """, access.model().objectKey(), id, instanceId, access.orgId(), access.userId(), access.version()) == 1);
    }

    boolean submitted(String key, long id) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT FROM t_sys_bill_approval WHERE object_key=? AND bill_id=?)", Boolean.class, key, id));
    }

    /** 原单只对本组织的申请人公开实例标识。保留值为空的条目，以区分他人发起的审批与从未提交的单据。 */
    private Map<Long, Long> instances(Access access, List<Long> billIds) {
        var args = new ArrayList<Object>();
        args.add(access.userId());
        args.add(access.model().objectKey());
        args.add(access.orgId());
        args.addAll(billIds);
        var ids = new HashMap<Long, Long>();
        jdbc.query("""
                SELECT bill_id, CASE WHEN applicant_id=? THEN instance_id END
                FROM t_sys_bill_approval WHERE object_key=? AND org_id=? AND bill_id IN (
                """ + String.join(",", Collections.nCopies(billIds.size(), "?")) + ")", row -> {
            ids.put(row.getLong(1), row.getObject(2, Long.class));
        }, args.toArray());
        return ids;
    }

    boolean canListRounds(Access access, long id) {
        return instances(access, List.of(id)).get(id) != null;
    }

    List<BillRecordVO> attach(Access access, List<BillRecordVO> records) {
        if (!access.model().workflowEnabled() || records.isEmpty()) {
            return records;
        }
        var ids = instances(access, records.stream().map(BillRecordVO::id).distinct().toList());
        // 有审批记录的退回单不能删除，且仅原申请人能重新提交。
        return records.stream().map(record -> {
            var instance = ids.get(record.id());
            var current = record.withCurrentInstance(instance);
            if (!ids.containsKey(record.id())) {
                return current;
            }
            var actions = access.model().dataPolicy() == null ? BillRowActions.forCreator(access, record) : record.rowActions();
            return current.withRowActions(actions.stream()
                    .filter(action -> !"delete".equals(action) && (instance != null || !"submit".equals(action))).toList());
        }).toList();
    }

    record Locked(Approval approval, int version) {
    }

    Locked lock(BillDefinitionForm model, long id, long instanceId) {
        BillChecks.requireContext(model.objectKey());
        // 首查只取得受信归属。先锁业务主单，再锁轮次并复核绑定，和提交、重提保持相同顺序。
        String sql = """
                SELECT org_id,applicant_id,definition_version FROM t_sys_bill_approval
                WHERE object_key=? AND bill_id=? AND instance_id=? AND outcome IS NULL
                """;
        var records = jdbc.query(sql, (row, index) -> new Approval(row.getLong(1), row.getLong(2), row.getInt(3)),
                model.objectKey(), id, instanceId);
        current(records.size() == 1);
        var bound = records.getFirst();
        int version = tables.lockSubmitted(model, bound.orgId(), bound.applicantId(), id);
        current(jdbc.queryForList(sql + " AND org_id=? AND applicant_id=? AND definition_version=? FOR UPDATE",
                model.objectKey(), id, instanceId, bound.orgId(), bound.applicantId(), bound.definitionVersion()).size() == 1);
        return new Locked(bound, version);
    }

    void complete(BillDefinitionForm model, long id, long instanceId, Outcome outcome) {
        var locked = lock(model, id, instanceId);
        var approval = locked.approval();
        tables.complete(model, approval.orgId(), approval.applicantId(), id, locked.version(), outcome == Outcome.APPROVED);
        current(jdbc.update("""
                UPDATE t_sys_bill_approval SET outcome=?
                WHERE object_key=? AND bill_id=? AND instance_id=? AND outcome IS NULL
                """, outcome.name(), model.objectKey(), id, instanceId) == 1);
        jdbc.update("DELETE FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", model.objectKey(), id);
    }
}
