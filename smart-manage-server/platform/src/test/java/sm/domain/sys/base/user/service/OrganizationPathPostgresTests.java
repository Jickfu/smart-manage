package sm.domain.sys.base.user.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.service.OrgReferenceService;
import sm.domain.sys.base.org.service.OrgTestSupport;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.contract.OrganizationMemberReader.Seat;
import sm.domain.sys.base.user.converter.UserConverter;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserExportForm;
import sm.domain.sys.base.user.model.form.UserListForm;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OrganizationPathPostgresTests {
    private static final long ROOT = -946200001L;
    private static final long BRANCH = -946200002L;
    private static final long USER = -946200003L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(OrgMapper.class, UserMapper.class, UserAssignmentMapper.class);

    @AfterEach
    void cleanUp() {
        database.jdbc.update("DELETE FROM t_sys_user_assignment WHERE user_id=?", USER);
        database.jdbc.update("DELETE FROM t_sys_user WHERE id=?", USER);
        database.jdbc.update("DELETE FROM t_sys_org_number_history WHERE org_id IN (SELECT id FROM t_sys_org WHERE id IN (?, ?) OR parent_id=?)", ROOT, BRANCH, BRANCH);
        database.jdbc.update("DELETE FROM t_sys_org WHERE id IN (?, ?) OR parent_id=?", ROOT, BRANCH, BRANCH);
    }

    @Test
    void workflowReviewRequiresATransactionAndRejectsConcurrentAssignmentChanges() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml");
        var service = new UserAssignmentReferenceService(session.getMapper(UserAssignmentMapper.class));
        assertThrows(IllegalStateException.class, service::lockForWorkflowReview);
        // 独立连接模拟正在维护任职。即使未命中已有行，也不能让审核忽略可能新增的任职。
        try (var maintenance = database.jdbc.getDataSource().getConnection(); var statement = maintenance.createStatement()) {
            maintenance.setAutoCommit(false);
            statement.executeUpdate("UPDATE t_sys_user_assignment SET position=position WHERE false");
            var failure = assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> {
                database.jdbc.execute("SET LOCAL statement_timeout = '3s'");
                service.lockForWorkflowReview();
            }));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
            maintenance.rollback();
        }
        database.transaction.executeWithoutResult(status -> service.lockForWorkflowReview());
    }

    @Test
    void reviewSeatsAndRuntimeResolveTheSameExplicitAssignmentsWithoutDefaultRole() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml");
        var service = new UserAssignmentReferenceService(session.getMapper(UserAssignmentMapper.class));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                INSERT INTO t_sys_org(id,name,number,number_path,name_path)
                VALUES (?, '总部', 'verify-root','verify-root','总部'), (?, '分部','verify-branch','verify-branch','分部')
                """, ROOT, BRANCH);
            database.jdbc.update("INSERT INTO t_sys_user(id,username,name,number,password) VALUES (?, 'verify-review','复核人','verify-review','')", USER);
            database.jdbc.update("""
                INSERT INTO t_sys_user_assignment(id,user_id,org_id,position,is_primary,is_org_leader)
                VALUES (?, ?, ?, '主职',true,false), (?, ?, ?, '兼职',false,true)
                """, ROOT, USER, ROOT, BRANCH, USER, BRANCH);
            database.jdbc.update("INSERT INTO t_sys_role(id,name,number) VALUES (?, '复核岗','verify-review')", USER);
            database.jdbc.update("UPDATE t_sys_role_default SET role_id=?", USER);
            database.jdbc.update("INSERT INTO t_sys_user_role(id,user_id,org_id,role_id) VALUES (?,?,?,?)", USER, USER, ROOT, USER);
            var scope = Set.of(ROOT, BRANCH);
            assertEquals(List.of(new Seat(ROOT, USER, USER, false, ROOT, USER)), service.resolveSeats(scope, Set.of(), Set.of(USER), false));
            assertEquals(List.of(new Seat(BRANCH, USER, null, true, BRANCH, null)), service.resolveSeats(scope, Set.of(), Set.of(), true));
            assertEquals(List.of(USER), service.resolveMembers(ROOT, Set.of(USER), Set.of(USER), false));
            assertTrue(service.resolveMembers(BRANCH, Set.of(), Set.of(USER), false).isEmpty());
            database.jdbc.update("UPDATE t_sys_user SET enabled=false WHERE id=?", USER);
            assertTrue(service.resolveSeats(scope, Set.of(USER), Set.of(USER), true).isEmpty());
        });
    }

    @Test
    void archivedRootRemainsAFilterForDisabledUsersButNotAnAssignmentOption() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml");
        var organizations = session.getMapper(OrgMapper.class);
        var users = session.getMapper(UserMapper.class);
        var assignments = session.getMapper(UserAssignmentMapper.class);
        var commands = OrgTestSupport.commands(organizations, new UserAssignmentReferenceService(assignments));
        database.jdbc.update("""
                INSERT INTO t_sys_org(id, name, number, number_path, name_path)
                VALUES (?, '原总部', 'verify-root', 'verify-root', '原总部')
                """, ROOT);
        database.jdbc.update("""
                INSERT INTO t_sys_user(id, username, name, number, password, enabled)
                VALUES (?, 'verify-tree-user', '原成员', 'verify-tree-user', '', false)
                """, USER);
        database.jdbc.update("""
                INSERT INTO t_sys_user_assignment(id, user_id, org_id, position, is_primary, is_org_leader)
                VALUES (?, ?, ?, '测试', true, false)
                """, USER, USER, ROOT);
        database.transaction.executeWithoutResult(status -> commands.archive(OrgTestSupport.status(organizations, ROOT)));

        assertTrue(commands.tree(false).stream().noneMatch(node -> node.getId().equals(ROOT)));
        assertTrue(commands.tree(true).stream().anyMatch(node -> node.getId().equals(ROOT) && node.getArchived()));
        assertTrue(commands.options().stream().noneMatch(node -> node.getId().equals(ROOT)));
        var references = new OrgReferenceService(organizations);
        var service = new UserService(users, new UserAssignmentLoader(assignments, references), references,
                null, null, null, Mappers.getMapper(UserConverter.class));
        var form = new UserListForm();
        form.setOrgId(ROOT);
        assertEquals(List.of(USER), service.listPage(form).getRecords().stream().map(user -> user.getId()).toList());
        form.setUnassigned(true);
        form.setKeyword("verify-tree-user");
        assertTrue(service.listPage(form).getRecords().isEmpty());
    }

    @Test
    void singleTableAndJoinedUserFiltersMatchLiteralText() throws Exception {
        var users = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml")
                .getMapper(UserMapper.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            long other = USER - 1;
            var ids = List.of(USER, other);
            String literal = "研发_10%\\主管";
            database.jdbc.update("""
                    INSERT INTO t_sys_user(id, username, name, number, password)
                    VALUES (?, 'verify-filter-a', ?, 'verify-filter-a', ''),
                           (?, 'verify-filter-b', '研发X100主管', 'verify-filter-b', '')
                    """, USER, literal, other);
            var form = new UserExportForm();
            for (String operator : List.of("CONTAINS", "NOT_CONTAINS", "STARTS_WITH", "ENDS_WITH", "EQ", "NE")) {
                form.setFilters("""
                        [{"field":"name","operator":"%s","value":"研发_10%%\\\\主管"}]
                        """.formatted(operator));
                long expected = operator.equals("NOT_CONTAINS") || operator.equals("NE") ? other : USER;
                var wrapper = new LambdaQueryWrapper<UserEntity>().in(UserEntity::getId, ids);
                ListQueryUtil.apply(wrapper, form, Map.of("name", ListQueryUtil.string(UserEntity::getName, true)));
                assertEquals(List.of(expected), users.selectList(wrapper).stream().map(UserEntity::getId).toList(), operator);

                var query = UserListQuery.from(form, null);
                var result = users.selectScopedPage(new Page<>(), null, null, false, ids, query.conditions());
                assertEquals(List.of(expected), result.getRecords().stream().map(UserEntity::getId).toList(), operator);
            }
            form.setFilters(null);
            form.setKeyword(literal);
            var query = UserListQuery.from(form, null);
            var result = users.selectScopedPage(new Page<>(), query.keyword(), null, false, ids, query.conditions());
            assertEquals(List.of(USER), result.getRecords().stream().map(UserEntity::getId).toList());
        });
    }

    @Test
    void renamingAnOrganizationUpdatesItsDescendantsOnceAndLeavesOtherRootsAlone() throws Exception {
        var organizations = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml")
                .getMapper(OrgMapper.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                    INSERT INTO t_sys_org (id, name, number, number_path, name_path)
                    VALUES (?, '旧根', 'verify-root', 'verify-root', '旧根'),
                           (?, '独立', 'verify-other', 'verify-other', '独立')
                    """, ROOT, BRANCH);
            database.jdbc.update("""
                    INSERT INTO t_sys_org (id, name, number, number_path, name_path, parent_id, version)
                    SELECT ? - seq, '组' || seq, 'verify-' || seq, 'verify-root/verify-' || seq, '旧根/组' || seq, ?, 7
                    FROM generate_series(1, 500) seq
                    """, BRANCH, ROOT);
            var root = organizations.selectById(ROOT);
            root.setName("新根");
            root.setNamePath("新根");
            root.setUpdateUser(1L);
            root.setUpdateTime(java.time.LocalDateTime.now());
            assertEquals(1, organizations.updateById(root));
            assertTrue(organizations.refreshDescendantPaths(root));

            assertEquals(500, database.jdbc.queryForObject("""
                    SELECT count(*) FROM t_sys_org WHERE parent_id = ? AND version = 8
                      AND name_path = '新根/' || name AND number_path = 'verify-root/' || number
                      AND update_time = (SELECT update_time FROM t_sys_org WHERE id = ?)
                      AND update_user IS NOT DISTINCT FROM (SELECT update_user FROM t_sys_org WHERE id = ?)
                    """, Integer.class, ROOT, ROOT, ROOT));
            assertEquals(0, organizations.selectById(BRANCH).getVersion());
            assertEquals(1, organizations.selectById(ROOT).getVersion());
        });
    }

    @Test
    void ancestorRenameIncludesNewGrandchildInPathsUserListAndWorkbook() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/user/UserMapper.xml");
        var organizations = session.getMapper(OrgMapper.class);
        var users = session.getMapper(UserMapper.class);
        var assignments = session.getMapper(UserAssignmentMapper.class);
        var commands = OrgTestSupport.commands(organizations, new UserAssignmentReferenceService(assignments));
        database.jdbc.update("""
                INSERT INTO t_sys_org(id, name, number, number_path, name_path, parent_id)
                VALUES (?, '原总部', 'verify-root', 'verify-root', '原总部', NULL),
                       (?, '分部', 'verify-branch', 'verify-root/verify-branch', '原总部/分部', ?)
                """, ROOT, BRANCH, ROOT);
        var grandchild = new OrgSaveForm();
        grandchild.setParentId(BRANCH);
        grandchild.setOrgType(OrgType.DEPARTMENT);
        grandchild.setNumber("verify-team");
        grandchild.setName("小组");
        var rename = new OrgSaveForm();
        rename.setId(ROOT);
        rename.setVersion(0);
        rename.setOrgType(OrgType.COMPANY);
        rename.setNumber("verify-new");
        rename.setName("新总部");
        // 孙组织插入但尚未提交时启动祖先改码。只锁父节点会导致后代扫描漏掉这次新增。
        database.verifyContention(() -> {
            Long teamId = commands.save(grandchild);
            database.jdbc.update("""
                    INSERT INTO t_sys_user(id, username, name, number, password, enabled)
                    VALUES (?, 'verify-tree-user', '小组成员', 'verify-tree-user', '', true)
                    """, USER);
            database.jdbc.update("""
                    INSERT INTO t_sys_user_assignment(id, user_id, org_id, position, is_primary, is_org_leader)
                    VALUES (?, ?, ?, '测试', true, false)
                    """, USER, USER, teamId);
        }, () -> commands.save(rename));

        var team = organizations.selectById(database.jdbc.queryForObject("SELECT org_id FROM t_sys_user_assignment WHERE user_id=?", Long.class, USER));
        assertEquals("verify-new/verify-branch/verify-team", team.getNumberPath());
        assertEquals("新总部/分部/小组", team.getNamePath());
        var references = new OrgReferenceService(organizations);
        var assignmentLoader = new UserAssignmentLoader(assignments, references);
        var service = new UserService(users, assignmentLoader, references, null, null, null, Mappers.getMapper(UserConverter.class));
        var form = new UserExportForm();
        // 小组在筛选范围内，总部兼职在范围外。导出需要保留这个兼职。
        database.jdbc.update("""
                INSERT INTO t_sys_user_assignment(id, user_id, org_id, position, is_primary, is_org_leader)
                VALUES (?, ?, ?, '兼职', false, false)
                """, ROOT, USER, ROOT);
        form.setOrgId(BRANCH);
        form.setIncludeDescendants(true);
        form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
        assertEquals(List.of(ROOT), references.requireScopeIds(ROOT, false));
        assertThrows(BizException.class, () -> references.requireScopeIds(-1L, true));
        assertNull(UserListQuery.from(new UserExportForm(), references).orgIds());
        form.setUnassigned(true);
        assertNull(UserListQuery.from(form, references).orgIds());
        form.setUnassigned(false);
        database.jdbc.update("UPDATE t_sys_org SET enabled=false, archived=true, archived_at=localtimestamp WHERE id=?", team.getId());
        var listed = service.listPage(form).getRecords();
        assertEquals(List.of(USER), listed.stream().map(user -> user.getId()).toList());
        assertEquals(1, listed.getFirst().getAssignments().size());
        assertEquals(team.getNamePath(), listed.getFirst().getAssignments().getFirst().getOrgNamePath());

        var artifacts = mock(FileArtifactGateway.class);
        var excel = new ExcelWorkbookService();
        new UserExportService(users, assignmentLoader, references, excel, artifacts).export(form);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());
        var rows = excel.read(bytes.getValue(), UserExcelSchema.EXPORT_HEADERS);
        assertEquals("小组;新总部", rows.getFirst().values().get("任职组织"));
        assertEquals(List.of("verify-tree-user"), rows.stream().map(row -> row.values().get("登录账号")).toList());
    }
}
