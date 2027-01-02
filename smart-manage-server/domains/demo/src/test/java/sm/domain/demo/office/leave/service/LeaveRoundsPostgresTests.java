package sm.domain.demo.office.leave.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;

import jakarta.validation.Validation;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.demo.office.common.OfficeReferenceReader;
import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.converter.LeaveConverterImpl;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentSnapshotMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveAttachmentSnapshotEntity;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveSubmitForm;
import sm.domain.demo.office.leave.model.vo.LeaveDetailVO;
import sm.domain.sys.base.attachment.contract.AttachmentGateway;
import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowSubmission;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class LeaveRoundsPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(LeaveMapper.class, LeaveAttachmentEntryMapper.class, LeaveAttachmentSnapshotMapper.class);

    @BeforeAll
    static void migrate() {
        var jdbc = new PostgresWriteFixture().jdbc;
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        var platform = Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/platform/migration").cleanDisabled(true).validateMigrationNaming(true).load();
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            context.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @Test
    void crossDocumentDraftUsesLeaveRulesAndRollsBackWithTheCaller() throws Exception {
        var session = database.session();
        var pagination = session.getConfiguration().getInterceptors().stream().filter(MybatisPlusInterceptor.class::isInstance)
                .map(MybatisPlusInterceptor.class::cast).findFirst().orElseThrow();
        pagination.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        var leaves = session.getMapper(LeaveMapper.class);
        var scope = new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L));
        var user = mock(CurrentUserContext.class);
        when(user.getOrgId()).thenReturn(11L);
        when(user.getUserId()).thenReturn(7L);
        var users = mock(UserReferenceReader.class);
        when(users.findByIds(List.of(7L))).thenReturn(Map.of(7L, new UserReference(7L, "U07", "申请人", "private", "hidden@example.org", true))).thenReturn(Map.of());
        String number = "LV-OBJECT-%_";
        var writer = new LeaveWriter(leaves, session.getMapper(LeaveAttachmentEntryMapper.class), scope, user, (reference, input) -> number);
        var date = LocalDate.of(2026, 1, 1);
        var draft = new BillDraft(11L, date, Map.of("leaveType", "PERSONAL", "startTime", "2026-01-02T09:00",
                "endTime", "2026-01-03T12:00", "days", "1.50", "reason", "  事由  "), Map.of());
        try (var validators = Validation.buildDefaultValidatorFactory(); var login = mockStatic(StpUtil.class)) {
            var provider = new LeaveBillProvider(leaves, scope, user, users, writer, validators.getValidator());
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                // 同号的外组织本人单、同组织其他人的单据都不属于当前业务对象查询范围。
                database.jdbc.update("""
                        INSERT INTO t_demo_leave(id,number,client_key,org_id,applicant_id,biz_date,leave_type,start_time,end_time,days,reason)
                        VALUES (-944309001,?,?,12,7,current_date,'ANNUAL',current_date,current_date+1,1,'外组织'),
                               (-944309002,?,?,11,8,current_date,'ANNUAL',current_date,current_date+1,1,'其他申请人')
                        """, number, UUID.randomUUID().toString(), "LV-OBJECT-2", UUID.randomUUID().toString());
                long id = provider.createDraft(draft);
                var header = new BillPage.Item(id, 0, number, date, "A");
                var page = provider.query(new BillQuery(1, 10, number));
                assertThat(page.total()).isOne();
                assertThat(page.records()).containsExactly(header);
                assertThat(provider.query(new BillQuery(1, 10, null)).records()).containsExactly(header);
                assertThat(provider.query(new BillQuery(1, 10, "LV-OBJECT-%")).records()).isEmpty();
                assertThrows(BizException.class, () -> provider.read(-944309001L));
                assertThrows(BizException.class, () -> provider.read(-944309002L));
                var record = provider.read(id);
                assertThat(record.header()).isEqualTo(header);
                assertThat(record.head().values()).isEqualTo(Map.of(
                        "applicantId", "7", "leaveType", "PERSONAL", "startTime", "2026-01-02T09:00",
                        "endTime", "2026-01-03T12:00", "days", "1.50", "reason", "事由"));
                assertThat(record.head().references()).isEqualTo(Map.of("applicantId", List.of(new BillDocument.Reference(7L, "U07", "申请人"))));
                assertThat(record.entries()).isEmpty();
                assertThat(provider.read(id).head().references().get("applicantId")).containsExactly(new BillDocument.Reference(7L, null, null));
                assertThat(leaves.selectById(id).getOrgId()).isEqualTo(11L);
            });
            login.verify(() -> StpUtil.checkPermission(LeavePermission.SAVE));
        }
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM t_demo_leave WHERE number=?", Long.class, number)).isZero();
    }

    @Test
    void referencesProjectSelectedPropertiesAndFilterOnlyVisibleLeaves() throws Exception {
        var session = database.session();
        var pagination = session.getConfiguration().getInterceptors().stream().filter(MybatisPlusInterceptor.class::isInstance)
                .map(MybatisPlusInterceptor.class::cast).findFirst().orElseThrow();
        pagination.addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        var scope = new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L));
        var user = mock(CurrentUserContext.class);
        when(user.getOrgId()).thenReturn(11L);
        var provider = new LeaveBillProvider(session.getMapper(LeaveMapper.class), scope, user, null, null, null);
        var ref = new BillObjectRef("demo.office.leave", 2, "reason", List.of(
                new BillObjectRef.Property("field:startTime", "开始时间", "DATETIME"),
                new BillObjectRef.Property("field:endTime", "结束时间", "DATETIME"),
                new BillObjectRef.Property("field:days", "请假天数", "DECIMAL"),
                new BillObjectRef.Property("field:leaveType", "请假类型", "ENUM"),
                new BillObjectRef.Property("bizDate", "业务日期", "DATE"),
                new BillObjectRef.Property("billStatus", "状态", "TEXT")));
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                database.jdbc.update("""
                        INSERT INTO t_demo_leave(id,number,client_key,org_id,applicant_id,biz_date,leave_type,start_time,end_time,days,reason)
                        VALUES (944309011,'LV-A',?,11,7,'2031-02-03','PERSONAL','2031-02-03 09:00','2031-02-04 12:10:15.123400',1.50,'休假%_'),
                               (944309012,'LV-B',?,11,7,'2031-02-03','ANNUAL','2031-02-03 09:00','2031-02-04 12:10:15.123',1.00,'休假'),
                               (944309013,'LV-C',?,11,8,current_date,'ANNUAL',current_date,current_date+1,1,'其他申请人'),
                               (944309014,'LV-D',?,12,7,current_date,'ANNUAL',current_date,current_date+1,1,'外组织')
                        """, UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString());
                var second = provider.references(ref, new BillReferenceQuery(2, 1, "LV-", null, null, null, null));
                assertThat(second.total()).isEqualTo(2);
                assertThat(second.records().getFirst().value("number")).isEqualTo("LV-B");
                assertThat(second.records().getFirst().value("field:endTime")).isEqualTo("2031-02-04T12:10:15.123");
                var matched = provider.references(ref, new BillReferenceQuery(1, 20, "%_", null, "field:days", "EQ", "1.50"));
                assertThat(matched.total()).isOne();
                var item = matched.records().getFirst();
                assertThat(item.name()).isEqualTo("休假%_");
                assertThat(item.properties()).isEqualTo(Map.of("field:startTime", "2031-02-03T09:00", "field:endTime", "2031-02-04T12:10:15.123400",
                        "field:days", "1.50", "field:leaveType", "PERSONAL", "bizDate", "2031-02-03", "billStatus", "A"));
                var ids = List.of(944309011L, 944309012L, 944309013L, 944309014L);
                var batch = provider.references(ref, new BillReferenceQuery(1, 1000, "", ids, "field:endTime", "EQ", item.value("field:endTime")));
                assertThat(batch.records()).containsExactly(item);
                assertThat(provider.references(ref, new BillReferenceQuery(1, 1, "", ids, null, null, null)).total()).isEqualTo(2);
                assertThat(provider.references(ref, new BillReferenceQuery(1, 1, "", List.of(), null, null, null)).records()).isEmpty();
                // LIST 传入的可见已用 ID 可能超过 PostgreSQL 的单条参数数量上限，仍须对整个交集分页。
                var many = LongStream.range(944309000L, 944309000L + 65536).boxed().toList();
                var page = provider.references(ref, new BillReferenceQuery(2, 1, "LV-", many, null, null, null));
                assertThat(page).isEqualTo(second);
            });
        }
    }

    @Test
    void homeSummaryCountsVisibleDraftsAndSubmissionsOnly() throws Exception {
        var scope = new LeaveDataScope((resource, action) -> {
            assertThat(resource).isEqualTo(LeaveResourceRegistration.RESOURCE_TYPE);
            assertThat(action).isEqualTo("VIEW");
            return new DataScope(false, true, Set.of(11L), 7L);
        });
        var service = new LeaveService(database.session().getMapper(LeaveMapper.class), null, null, scope, null, null, null, null, null, null);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 本人暂存、组织内已提交各一张，排除其他组织的申请和已审核的申请。
            for (int index = 0; index < 4; index++) {
                database.jdbc.update("""
                        INSERT INTO t_demo_leave (id,number,client_key,org_id,applicant_id,biz_date,leave_type,start_time,end_time,days,reason,bill_status)
                        VALUES (?,?,?,?,?,current_date,'ANNUAL',current_date,current_date + 1,1,'年假',?)
                        """, -944306001L - index, "LV-HOME-" + index, UUID.randomUUID().toString(), index % 2 == 0 ? 9L : 11L,
                        index == 0 ? 7L : 8L, List.of("A", "B", "A", "C").get(index));
            }
            var summary = service.homeSummary();
            assertThat(summary.saved()).isEqualTo(1);
            assertThat(summary.submitted()).isEqualTo(1);
        });
    }

    @Test
    void currentNumberLookupRequiresDetailAndCombinesOrganizationAndApplicantScopes() throws Exception {
        var scope = new LeaveDataScope((resource, action) -> {
            assertThat(resource).isEqualTo(LeaveResourceRegistration.RESOURCE_TYPE);
            assertThat(action).isEqualTo("VIEW");
            return new DataScope(false, true, Set.of(11L), 7L);
        });
        var participant = new LeaveWorkflowParticipant(database.session().getMapper(LeaveMapper.class), scope);
        var options = participant.fieldHints().get("leaveType").options();
        assertThat(options).extracting(option -> option.value()).containsExactly("ANNUAL", "SICK", "PERSONAL", "OTHER");
        assertThat(options).extracting(option -> option.label()).containsExactly("年假", "病假", "事假", "其他");
        var ids = List.of(-944302003L, -944302002L, -944302001L);
        var number = "LV-%_\\2026";
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            // 同号分属三个组织，首条不可见，后两条分别由本人、组织范围授权。
            for (int index = 0; index < ids.size(); index++) {
                database.jdbc.update("""
                INSERT INTO t_demo_leave (id,number,client_key,org_id,applicant_id,biz_date,leave_type,start_time,end_time,days,reason)
                VALUES (?,?,?,?,?,current_date,'ANNUAL',current_date,current_date + 1,1,'年假')
                """, ids.get(index), number, UUID.randomUUID().toString(), 9L + index, index == 1 ? 7L : 8L);
            }
            try (var login = mockStatic(StpUtil.class)) {
                assertThat(participant.findVisibleIdsByNumber(number, 3)).isEmpty();
                assertThat(participant.visibleNumbers(ids)).isEmpty();
                login.when(() -> StpUtil.hasPermission(LeavePermission.DETAIL)).thenReturn(true);
                assertThat(participant.findVisibleIdsByNumber("%", 3)).isEmpty();
                assertThat(participant.findVisibleIdsByNumber(number, 1)).containsExactly(ids.get(1));
                assertThat(participant.findVisibleIdsByNumber(number, 3)).containsExactly(ids.get(1), ids.get(2));
                assertThat(participant.visibleNumbers(ids)).isEqualTo(Map.of(ids.get(1), number, ids.get(2), number));
                assertThat(participant.visibleNumbers(List.of())).isEmpty();
            }
        });
    }

    @Test
    void deletingDraftMaterialUpdatesOnlyThatSelectionAndAllowsSubmitWithoutResaving() throws Exception {
        var session = database.session();
        var leaves = session.getMapper(LeaveMapper.class);
        var entries = session.getMapper(LeaveAttachmentEntryMapper.class);
        var snapshots = session.getMapper(LeaveAttachmentSnapshotMapper.class);
        var user = mock(CurrentUserContext.class);
        when(user.getOrgId()).thenReturn(1L);
        when(user.getUserId()).thenReturn(7L);
        var beans = new DefaultListableBeanFactory();
        var workflow = mock(WorkflowSubmission.class);
        when(workflow.submit(any())).thenReturn(-944301030L);
        beans.registerSingleton("workflow", workflow);
        var provider = beans.getBeanProvider(WorkflowSubmission.class);
        var scope = new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L));
        var resources = new LeaveResourceRegistration(leaves, entries, snapshots, scope, provider, user);
        var registry = new sm.system.resource.BusinessResourceRegistry(List.of(resources), null);
        var attachments = mock(AttachmentGateway.class);
        when(attachments.listForAggregate(any(), any())).thenReturn(List.of(file(96L, "保留材料")));
        var writer = new LeaveWriter(leaves, entries, scope, user, (reference, input) -> "LV-REMOVE");
        var commands = new LeaveTxService(leaves, entries, snapshots, new LeaveConverterImpl(), writer,
                attachments, provider, JsonMapper.builder().build(), mock(OfficeReferenceReader.class), List.of());
        var draft = LeaveSubmissionTests.sample();
        draft.setAttachmentIds(List.of(95L, 96L));
        assertThrows(IllegalStateException.class, () -> resources.removeAttachmentSelection("1", 95L));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var id = commands.save(draft);
            draft.setId(id);
            draft.setVersion(leaves.selectById(id).getVersion());
            try (var login = mockStatic(StpUtil.class)) {
                registry.requireAttachmentAllowed(resources.resourceType(), id.toString(), 95L, BusinessResourceAction.DELETE);
                var savepoint = status.createSavepoint();
                registry.removeAttachmentSelection(resources.resourceType(), id.toString(), 95L);
                assertThat(resources.selectedAttachmentIds(id.toString())).containsExactly(96L);
                status.rollbackToSavepoint(savepoint);
                session.clearCache();
                assertThat(resources.selectedAttachmentIds(id.toString())).containsExactlyInAnyOrder(95L, 96L);
                registry.removeAttachmentSelection(resources.resourceType(), id.toString(), 95L);
            }
            draft.setAttachmentIds(null);
            assertThat(commands.submit(draft)).isEqualTo(id);
            assertThat(database.jdbc.queryForList("SELECT attachment_id FROM t_demo_leave_attachment_snapshot WHERE leave_id=?", Long.class, id)).containsExactly(96L);
        });
    }

    @Test
    void failedStartRollsBackAndNewRoundFreezesItsOwnMaterials() throws Exception {
        var session = database.session();
        var leaves = session.getMapper(LeaveMapper.class);
        var workflow = mock(WorkflowSubmission.class);
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("workflow", workflow);
        var user = mock(CurrentUserContext.class);
        when(user.getOrgId()).thenReturn(1L);
        when(user.getUserId()).thenReturn(7L);
        var attachments = mock(AttachmentGateway.class);
        var oldFile = file(92L, "原件");
        var newFile = file(93L, "补充材料");
        when(attachments.listForAggregate(any(), any())).thenReturn(List.of(oldFile, newFile));
        var json = JsonMapper.builder().build();
        var entries = session.getMapper(LeaveAttachmentEntryMapper.class);
        var snapshots = session.getMapper(LeaveAttachmentSnapshotMapper.class);
        var scope = new LeaveDataScope((resource, action) -> new DataScope(false, true, Set.of(), 7L));
        var participant = new LeaveWorkflowParticipant(leaves, scope);
        var provider = beans.getBeanProvider(WorkflowSubmission.class);
        var resources = new LeaveResourceRegistration(leaves, entries, snapshots, scope, provider, user);
        var writer = new LeaveWriter(leaves, entries, scope, user, (reference, input) -> "LV-ROUND");
        var commands = new LeaveTxService(leaves, entries, snapshots, new LeaveConverterImpl(), writer,
                attachments, provider, json, mock(OfficeReferenceReader.class), List.of());
        var start = LeaveSubmissionTests.sample();
        start.setAttachmentIds(List.of(92L));
        var rounds = new ArrayList<WorkflowSubmission.Command>();
        when(workflow.submit(any())).thenThrow(new BizException(ResultEnum.PARAM_ERROR, "未配置流程"))
                .thenAnswer(invocation -> {
                    rounds.add(invocation.getArgument(0));
                    return -944301000L - rounds.size();
                });
        var failure = assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> submitWithSavePermission(commands, start)));
        assertThat(failure.getMessage()).contains("未配置流程");
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM t_demo_leave WHERE client_key=?", Integer.class, start.getClientKey())).isZero();
        assertThat(database.jdbc.queryForObject("SELECT count(*) FROM t_demo_leave_attachment_entry WHERE attachment_id=92", Integer.class)).isZero();

        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var id = submitWithSavePermission(commands, start);
            var first = leaves.selectById(id);
            assertThat(first.getBillStatus()).isEqualTo("B");
            participant.completed(id, first.getCurrentInstanceId(), WorkflowBusiness.Outcome.REJECTED);
            var draft = leaves.selectById(id);
            assertThat(draft.getBillStatus()).isEqualTo("A");
            try (var login = mockStatic(StpUtil.class)) {
                // 主单已退回暂存，仍不能删除或改写历史原件，也不能绕开选材分录单独确认新文件。
                assertThrows(BizException.class, () -> resources.requireAttachmentAllowed(id.toString(), 92L, BusinessResourceAction.DELETE));
                assertThrows(BizException.class, () -> resources.requireAttachmentAllowed(id.toString(), 92L, BusinessResourceAction.ATTACH));
                assertThrows(BizException.class, () -> resources.requireAllowed(id.toString(), BusinessResourceAction.ATTACH));
            }
            start.setId(id);
            start.setVersion(draft.getVersion());
            start.setRequestId(UUID.randomUUID());
            start.setDays(new BigDecimal("2.00"));
            start.setAttachmentIds(List.of(93L));
            assertThat(submitWithSavePermission(commands, start)).isEqualTo(id);
            var current = leaves.selectById(id);
            assertThat(current.getCurrentInstanceId()).isNotEqualTo(first.getCurrentInstanceId());
            assertThat(current.getLastOutcome()).isNull();
            assertThrows(BizException.class, () -> participant.lock(id, first.getCurrentInstanceId()));
            assertThat(rounds).hasSize(2);
            assertThat(rounds.getFirst().variables()).containsEntry("days", "4.00");
            assertThat(rounds.getLast().variables()).containsEntry("days", "2.00");
            var previous = json.readValue(rounds.getFirst().snapshot(), LeaveDetailVO.class);
            assertThat(previous.getAttachments()).containsExactly(oldFile);
            assertThat(previous.getClientKey()).isNull();
            assertThat(json.readValue(rounds.getLast().snapshot(), LeaveDetailVO.class).getAttachments()).containsExactly(newFile);
            assertThat(database.jdbc.queryForList("SELECT attachment_id FROM t_demo_leave_attachment_entry WHERE parent_id=?", Long.class, id)).containsExactly(93L);
            assertThat(database.jdbc.queryForList("SELECT attachment_id FROM t_demo_leave_attachment_snapshot WHERE leave_id=? ORDER BY attachment_id", Long.class, id)).containsExactly(92L, 93L);
            assertThat(resources.selectedAttachmentIds(id.toString())).containsExactly(93L);
            try (var login = mockStatic(StpUtil.class)) {
                // 当前单据可读时也须单独核对已移除的历史材料。仅参与旧轮次则不能读取本轮新文件。
                login.when(() -> StpUtil.hasPermission(LeavePermission.DETAIL)).thenReturn(true);
                resources.requireAttachmentAllowed(id.toString(), 93L, BusinessResourceAction.READ);
                assertThrows(BizException.class, () -> resources.requireAttachmentAllowed(id.toString(), 92L, BusinessResourceAction.READ));
                login.when(() -> StpUtil.hasPermission(LeavePermission.DETAIL)).thenReturn(false);
                when(workflow.canReadAny(LeaveResourceRegistration.BUSINESS_TYPE, id, List.of(first.getCurrentInstanceId()))).thenReturn(true);
                resources.requireAttachmentAllowed(id.toString(), 92L, BusinessResourceAction.READ);
                assertThrows(BizException.class, () -> resources.requireAttachmentAllowed(id.toString(), 93L, BusinessResourceAction.READ));
                // 两轮共用的同一份材料，业务方仅发起一次批量参与资格判断。
                var sharedRounds = Set.of(first.getCurrentInstanceId(), current.getCurrentInstanceId());
                for (Long instanceId : sharedRounds) {
                    var shared = new LeaveAttachmentSnapshotEntity();
                    shared.setLeaveId(id);
                    shared.setInstanceId(instanceId);
                    shared.setAttachmentId(94L);
                    snapshots.insert(shared);
                }
                when(workflow.canReadAny(eq(LeaveResourceRegistration.BUSINESS_TYPE), eq(id), argThat(ids -> ids != null && Set.copyOf(ids).equals(sharedRounds)))).thenReturn(true);
                resources.requireAttachmentAllowed(id.toString(), 94L, BusinessResourceAction.READ);
                verify(workflow).canReadAny(eq(LeaveResourceRegistration.BUSINESS_TYPE), eq(id), argThat(ids -> Set.copyOf(ids).equals(sharedRounds)));
            }
            participant.completed(id, current.getCurrentInstanceId(), WorkflowBusiness.Outcome.APPROVED);
            assertThat(leaves.selectById(id).getBillStatus()).isEqualTo("C");
        });
    }

    @Test
    void scopeMatchesApplicantOrOrganizationWithoutReservingAPrimaryKey() throws Exception {
        var leaves = database.session().getMapper(LeaveMapper.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                    INSERT INTO t_demo_leave (id, number, client_key, org_id, applicant_id, biz_date, leave_type, start_time, end_time, days, reason)
                    VALUES (-1, 'LV-SCOPE', ?, 10, 11, current_date, 'PERSONAL', current_date, current_date + 1, 1, '可见范围')
                    """, UUID.randomUUID().toString());
            assertThat(visibleCount(leaves, false, Set.of(), 11L)).isZero();
            assertThat(visibleCount(leaves, true, Set.of(), 12L)).isZero();
            assertThat(visibleCount(leaves, true, Set.of(), 11L)).isOne();
            assertThat(visibleCount(leaves, false, Set.of(10L), 12L)).isOne();
            assertThat(visibleCount(leaves, true, Set.of(10L), 12L)).isOne();
            assertThat(visibleCount(leaves, true, Set.of(13L), 11L)).isOne();
        });
    }

    private Long submitWithSavePermission(LeaveTxService commands, LeaveSubmitForm form) {
        try (var login = mockStatic(StpUtil.class)) {
            Long id = commands.submit(form);
            login.verify(() -> StpUtil.checkPermission(LeavePermission.SAVE));
            return id;
        }
    }

    private long visibleCount(LeaveMapper mapper, boolean self, Set<Long> organizations, Long userId) {
        var scope = new LeaveDataScope((resource, action) -> new DataScope(false, self, organizations, userId));
        var query = new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getId, -1L);
        scope.apply(query, "VIEW");
        return mapper.selectCount(query);
    }

    private AttachmentReference file(Long id, String remark) {
        var file = new AttachmentReference();
        file.setId(id);
        file.setRemark(remark);
        return file;
    }
}
