package sm.domain.sys.base.org.service;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.dao.DuplicateKeyException;

import sm.domain.sys.base.org.contract.OrgReferenceCount;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.service.UserAssignmentReferenceService;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 真实行锁、编码历史和影响统计的跨表边界。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OrgChangePostgresTests {
    private static final long ROOT = -9475010L;
    private static final long CHILD = -9475011L;
    private static final long USER = -9475012L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(OrgMapper.class, UserAssignmentMapper.class);
    private OrgMapper mapper;
    private OrgService commands;
    private OrgImpactService impact;

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session();
        mapper = session.getMapper(OrgMapper.class);
        var assignments = new UserAssignmentReferenceService(session.getMapper(UserAssignmentMapper.class));
        commands = OrgTestSupport.commands(mapper, assignments);
        impact = new OrgImpactService(mapper, new OrgChangePolicy(mapper), assignments,
                List.of(ids -> List.of(new OrgReferenceCount("引用组织数", ids.size()))));
    }

    @Test
    void onlyTheOriginalOrganizationCanReclaimAnEarlierNumber() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            assertEquals(1L, mapper.selectNumberOwner("SM"));
            insertTree();
            var rename = rename();
            rename.setNumber("verify-impact-next");
            commands.save(rename);
            assertEquals(ROOT, mapper.selectNumberOwner("verify-impact-next"));
            assertEquals(ROOT, mapper.selectNumberOwner("verify-impact-parent"));
            rename.setId(null);
            rename.setNumber("verify-impact-parent");
            var failure = assertThrows(BizException.class, () -> commands.save(rename));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
            rename.setId(ROOT);
            rename.setVersion(1);
            commands.save(rename);
            assertEquals("verify-impact-parent/verify-impact-child", mapper.selectById(CHILD).getNumberPath());
        });
    }

    @Test
    void directSqlCannotReassignAFormerCodeToAnotherOrganization() {
        assertThrows(DuplicateKeyException.class, () -> database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            insertTree();
            database.jdbc.update("UPDATE t_sys_org SET number='verify-impact-next' WHERE id=?", ROOT);
            database.jdbc.update("UPDATE t_sys_org SET number='verify-impact-parent' WHERE id=?", CHILD);
        }));
    }

    @Test
    void previewCountsTheActualAffectedScopeAndExecutionRechecksAllVersions() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            insertTree();
            database.jdbc.update("""
                    INSERT INTO t_sys_user(id, username, name, number, password, enabled)
                    VALUES (?, 'verify-impact', '组织影响', 'verify-impact', '', true)
                    """, USER);
            database.jdbc.update("""
                    INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary)
                    VALUES (?, ?, ?, '主职', true), (?, ?, ?, '兼职', false)
                    """, ROOT, USER, ROOT, CHILD, USER, CHILD);
            var root = OrgTestSupport.status(mapper, ROOT);
            var both = OrgTestSupport.status(mapper, ROOT, CHILD);
            var preview = impact.previewStatus(root, OrgStatusAction.ARCHIVE);
            assertEquals(1, preview.descendantCount());
            assertEquals(1, preview.primaryUserCount());
            assertEquals(1, preview.enabledPrimaryUserCount());
            assertEquals(0, preview.secondaryUserCount());
            assertEquals(1, preview.references().getFirst().count());
            assertEquals(2, preview.blockers().size());
            var batch = impact.previewStatus(both, OrgStatusAction.ARCHIVE);
            assertEquals(0, batch.descendantCount());
            assertEquals(1, batch.secondaryUserCount());
            assertEquals(1, batch.blockers().size());
            assertThrows(BizException.class, () -> commands.archive(both));

            var change = impact.previewSave(rename());
            assertEquals("原部门", change.items().getFirst().namePath());
            assertEquals("新部门", change.items().getFirst().targetNamePath());
            assertTrue(change.structureChanged());
            assertEquals(1, change.descendantCount());
            assertEquals(1, change.secondaryUserCount());
            assertEquals(2, change.references().getFirst().count());
            commands.save(rename());
            var conflict = assertThrows(BizException.class, () -> commands.archive(both));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), conflict.getCode());
            assertFalse(mapper.selectById(ROOT).getArchived());
            assertFalse(mapper.selectById(CHILD).getArchived());
        });
    }

    @Test
    void aChangedAncestorOfTheTargetRequiresAnotherPreviewBeforeMoving() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            insertTree();
            var move = new OrgSaveForm();
            move.setName("待移动部门");
            move.setNumber("verify-impact-move");
            move.setOrgType(OrgType.DEPARTMENT);
            Long sourceId = commands.save(move);
            move.setId(sourceId);
            move.setVersion(0);
            move.setParentId(CHILD);
            var before = impact.previewSave(move).items().getFirst();
            assertEquals(0, before.targetParentVersion());
            assertEquals("原部门/小组/待移动部门", before.targetNamePath());
            move.setTargetParentVersion(before.targetParentVersion());

            // 目标上级的父节点改名只推进目标子树版本，源组织版本仍为 0。
            commands.save(rename());
            var stale = assertThrows(BizException.class, () -> commands.save(move));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), stale.getCode());
            assertTrue(stale.getMsg().contains("重新预览"));
            assertNull(mapper.selectById(sourceId).getParentId());

            var after = impact.previewSave(move).items().getFirst();
            assertEquals(1, after.targetParentVersion());
            move.setTargetParentVersion(after.targetParentVersion());
            commands.save(move);
            assertEquals("新部门/小组/待移动部门", mapper.selectById(sourceId).getNamePath());

            move.setTargetParentVersion(null);
            move.setVersion(1);
            move.setName("已移动部门");
            assertNull(impact.previewSave(move).items().getFirst().targetParentVersion());
            commands.save(move);
            move.setVersion(2);
            move.setParentId(null);
            assertNull(impact.previewSave(move).items().getFirst().targetParentVersion());
            commands.save(move);
            assertEquals("已移动部门", mapper.selectById(sourceId).getNamePath());
        });
    }

    @Test
    void changingANewerParentWaitsForTheOlderChildBeforeTakingTheParentLock() throws Exception {
        insertTree();
        try {
            // 旧部门移到后建上级后，编号顺序与树层级相反。等待旧部门时不能已经锁住新上级。
            database.verifyContention(() -> mapper.selectForUpdate(List.of(CHILD)), () -> commands.save(rename()),
                    () -> assertEquals(ROOT, database.jdbc.queryForObject(
                            "SELECT id FROM t_sys_org WHERE id = ? FOR UPDATE NOWAIT", Long.class, ROOT)));
            assertEquals("新部门/小组", mapper.selectById(CHILD).getNamePath());
        } finally {
            database.jdbc.update("DELETE FROM t_sys_org_number_history WHERE org_id IN (?,?)", ROOT, CHILD);
            database.jdbc.update("DELETE FROM t_sys_org WHERE id IN (?,?)", ROOT, CHILD);
        }
    }

    private void insertTree() {
        database.jdbc.update("""
                INSERT INTO t_sys_org(id, name, number, number_path, name_path, parent_id)
                VALUES (?, '原部门', 'verify-impact-parent', 'verify-impact-parent', '原部门', NULL),
                       (?, '小组', 'verify-impact-child', 'verify-impact-parent/verify-impact-child', '原部门/小组', ?)
                """, ROOT, CHILD, ROOT);
    }

    private OrgSaveForm rename() {
        var form = new OrgSaveForm();
        form.setId(ROOT);
        form.setVersion(0);
        form.setOrgType(OrgType.COMPANY);
        form.setNumber("verify-impact-parent");
        form.setName("新部门");
        return form;
    }
}
