package sm.domain.demo.procurement.purchaserequisition.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.validation.Validation;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionNumberKeys;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.attachment.service.AttachmentTestSupport;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillMutation;
import sm.domain.sys.development.billdesign.contract.BillMutationListener;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.system.storage.FileStorageService;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseRequisitionWritePostgresTests {
    private enum Change {
        CONFIRM, DELETE, REMARK
    }

    private static final long ID = -946100001L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(PurchaseRequisitionMapper.class,
            PurchaseRequisitionEntryMapper.class, NumberRuleMapper.class, AttachmentMapper.class, BizAttachmentMapper.class);
    private final FileStorageService storage = mock(FileStorageService.class);
    private final AtomicReference<DataScope> currentScope = new AtomicReference<>(new DataScope(false, true, Set.of(), 1L));
    private final PurchaseRequisitionDataScope scope = new PurchaseRequisitionDataScope((resource, action) -> currentScope.get());
    private PurchaseRequisitionMapper mapper;
    private PurchaseRequisitionTxService requisitions;
    private AttachmentService attachments;
    private final BillMutationListener relations = mock(BillMutationListener.class);
    private PurchaseRequisitionWriter writer;
    private PurchaseRequisitionEntryMapper entries;
    private final CurrentUserContext context = mock(CurrentUserContext.class);

    @BeforeAll
    static void migratePurchaseDomain() {
        // 验证脚本仅预装平台。领域用例不能依赖 app 测试执行顺序或其他测试创建的隔离库。
        var jdbc = new PostgresWriteFixture().jdbc;
        var name = jdbc.queryForObject("SELECT current_database()", String.class);
        org.junit.jupiter.api.Assertions.assertTrue(name != null && name.startsWith("smart_manage_verify_"));
        var platform = Flyway.configure().dataSource(jdbc.getDataSource()).locations("classpath:db/platform/migration")
                .cleanDisabled(true).validateMigrationNaming(true).load();
        try (var context = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            context.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/attachment/AttachmentMapper.xml",
                "mapper/sys/base/numberrule/NumberRuleMapper.xml", "mapper/demo/procurement/purchaserequisition/PurchaseRequisitionMapper.xml");
        mapper = session.getMapper(PurchaseRequisitionMapper.class);
        attachments = AttachmentTestSupport.service(session, database.transaction.getTransactionManager(),
                new PurchaseRequisitionResourceRegistration(mapper, scope), 1L, storage);
        var numbers = session.getMapper(NumberRuleMapper.class);
        when(context.getUserId()).thenReturn(1L);
        when(context.getOrgId()).thenReturn(1L);
        // 使用真实计数器并固定测试分段，模拟切换新规则后第一号与本组织的历史单号相同。
        entries = session.getMapper(PurchaseRequisitionEntryMapper.class);
        writer = new PurchaseRequisitionWriter(context, mapper, entries,
                (reference, input) -> "verify-pr-" + numbers.nextValue(PurchaseRequisitionNumberKeys.PURCHASE_REQUISITION,
                        input.orgId().toString(), "20990102", 1L),
                scope);
        requisitions = new PurchaseRequisitionTxService(writer, mapper, entries, attachments, scope, List.of(relations));
        database.jdbc.update("""
                INSERT INTO t_demo_purchase_requisition(id, number, subject, org_id, applicant_id, biz_date)
                VALUES (?, 'verify-attachment-lock', '采购附件并发', 1, 1, current_date)
                """, ID);
    }

    @AfterEach
    void cleanUp() {
        database.jdbc.update("DELETE FROM t_sys_biz_attachment WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_attachment WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_demo_purchase_requisition_entry WHERE parent_id=?", ID);
        database.jdbc.update("DELETE FROM t_demo_purchase_requisition WHERE id=?", ID);
    }

    @ParameterizedTest
    @EnumSource(Change.class)
    void submissionFirstRejectsWaitingAttachmentWrite(Change change) {
        prepareAttachment(change);
        var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(
                this::submit, () -> changeAttachment(change)));
        assertEquals(ResultEnum.BILL_STATUS_ERROR.getCode(), assertInstanceOf(BizException.class, failure.getCause()).getCode());
        assertState(change == Change.CONFIRM ? "TEMP" : "ACTIVE", "原备注");
        verifyNoInteractions(storage);
    }

    @ParameterizedTest
    @EnumSource(Change.class)
    void attachmentWriteFirstCompletesBeforeSubmission(Change change) throws Exception {
        prepareAttachment(change);
        database.verifyContention(() -> changeAttachment(change), this::submit);
        assertState(change == Change.DELETE ? "DELETED" : "ACTIVE", change == Change.REMARK ? "新备注" : "原备注");
    }

    private void prepareAttachment(Change change) {
        boolean temporary = change == Change.CONFIRM;
        database.jdbc.update("""
                INSERT INTO t_sys_attachment(id, original_name, storage_type, object_key, status, create_user, upload_session_id, expires_at)
                VALUES (?, '采购文件', 'LOCAL', 'verify-purchase-lock', ?, 1, ?, CASE WHEN ? THEN now() + interval '1 hour' END)
                """, ID, temporary ? "TEMP" : "ACTIVE", temporary ? "session" : null, temporary);
        database.jdbc.update("""
                INSERT INTO t_sys_biz_attachment(id, attachment_id, biz_type, biz_id, remark) VALUES (?, ?, ?, ?, '原备注')
                """, ID, ID, PurchaseRequisitionResourceRegistration.RESOURCE_TYPE, temporary ? null : String.valueOf(ID));
    }

    @Test
    void emptyScopeDeniesNegativePrimaryKeysInQueriesAndStatistics() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                    INSERT INTO t_demo_purchase_requisition(id, number, subject, org_id, applicant_id, biz_date)
                    VALUES (-1, 'verify-empty-scope', '空范围', 1, 1, current_date)
                    """);
            currentScope.set(new DataScope(false, false, Set.of(), 1L));
            var query = new LambdaQueryWrapper<PurchaseRequisitionEntity>();
            scope.apply(query, PurchaseRequisitionResourceRegistration.ACTION_VIEW);
            assertEquals(List.of(), mapper.selectList(query));
            assertEquals(List.of(), mapper.selectStatusCounts(currentScope.get()));
        });
    }

    @Test
    void deleteRechecksAccessAfterWaitingForTheBillLock() {
        // 等待真实锁冲突后收回访问范围，模拟管理员在另一会话撤销角色授权。
        var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(
                () -> mapper.selectForUpdate(ID), () -> requisitions.deleteById(ID, 0),
                () -> currentScope.set(new DataScope(false, false, Set.of(), 1L))));
        assertEquals(ResultEnum.PERMISSION_ERROR.getCode(), assertInstanceOf(BizException.class, failure.getCause()).getCode());
        assertEquals("A", mapper.selectById(ID).getBillStatus());
        verifyNoInteractions(storage);
    }

    @Test
    void identicalRowsKeepTheirReceiptIdentityAcrossNativeReorderAndExplicitRemoval() {
        try (var login = mockStatic(StpUtil.class); var factory = Validation.buildDefaultValidatorFactory()) {
            var provider = new PurchaseRequisitionBillProvider(mapper, entries, scope, context, writer, factory.getValidator());
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var values = Map.<String, Object>of("materialName", "物料", "unit", "件", "quantity", "1");
                var draft = new BillDraft(1L, LocalDate.now(), Map.of("subject", "同值明细"), Map.of("items", List.of(values, values)));
                assertEquals(2, provider.prepareDraft(draft).entries().get("items").size());
                var receipt = provider.createDraftWithReceipt(draft, Map.of("items", List.of("first", "second")));
                var ids = receipt.rowIds().get("items");
                long first = ids.get("first");
                long second = ids.get("second");
                assertNotEquals(first, second);
                var saved = provider.read(receipt.id());
                assertEquals(List.of(first, second), saved.entries().get("items").stream().map(BillDocument.Row::id).toList());
                var form = newForm();
                form.setId(receipt.id());
                form.setVersion(saved.header().version());
                var left = form.getEntries().getFirst();
                left.setId(first);
                var right = newForm().getEntries().getFirst();
                right.setId(second);
                right.setRemark("移动后修改");
                // 漏行、重复、借用他单的 ID 均不能成为删除指令。
                assertThrows(BizException.class, () -> requisitions.save(form));
                form.setEntries(List.of(left, left));
                assertThrows(BizException.class, () -> requisitions.save(form));
                form.setId(ID);
                assertThrows(BizException.class, () -> requisitions.save(form));
                form.setId(receipt.id());
                form.setEntries(List.of(right, left));
                requisitions.save(form);
                var moved = provider.read(receipt.id());
                assertEquals(List.of(second, first), moved.entries().get("items").stream().map(BillDocument.Row::id).toList());
                assertEquals("移动后修改", moved.entries().get("items").getFirst().data().values().get("remark"));
                form.setVersion(moved.header().version());
                form.setEntries(List.of(left));
                form.setRemovedEntryIds(List.of(second));
                requisitions.save(form);
                assertEquals(List.of(first), provider.read(receipt.id()).entries().get("items").stream().map(BillDocument.Row::id).toList());
            });
        }
    }

    @Test
    void downstreamVetoRollsBackNativeRemovalAndParentUpdate() {
        var form = newForm();
        form.setId(ID);
        form.setVersion(0);
        database.transaction.executeWithoutResult(status -> requisitions.save(form));
        var saved = mapper.selectById(ID);
        long row = database.jdbc.queryForObject("SELECT id FROM t_demo_purchase_requisition_entry WHERE parent_id=?", Long.class, ID);
        form.setVersion(saved.getVersion());
        form.setSubject("不应保存");
        form.setRemovedEntryIds(List.of(row));
        var veto = new BizException(ResultEnum.DATA_CONFLICT, "源行已被引用");
        doThrow(veto).when(relations).saved(any(BillMutation.class));
        var failure = assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(status -> requisitions.save(form)));
        assertSame(veto, failure);
        assertEquals(saved.getVersion(), mapper.selectById(ID).getVersion());
        assertEquals(saved.getSubject(), mapper.selectById(ID).getSubject());
        assertEquals(row, database.jdbc.queryForObject("SELECT id FROM t_demo_purchase_requisition_entry WHERE parent_id=?", Long.class, ID));
    }

    @Test
    void skipsOccupiedNumberAndRollsBackCounterWithAggregate() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("UPDATE t_demo_purchase_requisition SET number='verify-pr-1' WHERE id=?", ID);
            var form = newForm();
            form.setExpectedOrgId(1L);
            Long newId = requisitions.submit(form);
            assertEquals("verify-pr-2", mapper.selectById(newId).getNumber());
            assertEquals("verify-pr-1", mapper.selectById(ID).getNumber());
        });
        assertEquals(0, database.jdbc.queryForObject("""
                SELECT count(*) FROM t_sys_number_counter WHERE rule_key=? AND scope_key='1' AND period_key='20990102'
                """, Integer.class, PurchaseRequisitionNumberKeys.PURCHASE_REQUISITION));
    }

    private void submit() {
        var form = newForm();
        form.setId(ID);
        form.setVersion(0);
        requisitions.submit(form);
    }

    private PurchaseRequisitionSubmitForm newForm() {
        var form = new PurchaseRequisitionSubmitForm();
        form.setSubject("采购附件并发");
        form.setBizDate(LocalDate.now());
        var entry = new PurchaseRequisitionEntryForm();
        entry.setMaterialName("物料");
        entry.setUnit("件");
        entry.setQuantity(BigDecimal.ONE);
        form.setEntries(List.of(entry));
        return form;
    }

    private void changeAttachment(Change change) {
        // 登录权限替身必须创建在实际执行写入的线程，资源归属、数据范围和状态均由真实业务策略判断。
        try (var login = mockStatic(StpUtil.class)) {
            switch (change) {
                case CONFIRM -> {
                    var command = new AttachmentPromoteCommand();
                    command.setAttachmentIds(List.of(ID));
                    command.setUploadSessions(Map.of(ID, "session"));
                    command.setBizType(PurchaseRequisitionResourceRegistration.RESOURCE_TYPE);
                    command.setBizId(String.valueOf(ID));
                    attachments.promote(command);
                }
                case DELETE -> attachments.delete(ID, null);
                case REMARK -> attachments.updateRemark(ID, ID, "新备注", null);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void assertState(String status, String remark) {
        assertEquals("B", database.jdbc.queryForObject("SELECT bill_status FROM t_demo_purchase_requisition WHERE id=?", String.class, ID));
        assertEquals(status, database.jdbc.queryForObject("SELECT status FROM t_sys_attachment WHERE id=?", String.class, ID));
        if ("DELETED".equals(status)) {
            assertEquals(0, database.jdbc.queryForObject("SELECT count(*) FROM t_sys_biz_attachment WHERE attachment_id=?", Integer.class, ID));
        } else {
            var mapping = database.jdbc.queryForMap("SELECT biz_id, remark FROM t_sys_biz_attachment WHERE attachment_id=?", ID);
            assertEquals("TEMP".equals(status) ? null : String.valueOf(ID), mapping.get("biz_id"));
            assertEquals(remark, mapping.get("remark"));
        }
    }
}
