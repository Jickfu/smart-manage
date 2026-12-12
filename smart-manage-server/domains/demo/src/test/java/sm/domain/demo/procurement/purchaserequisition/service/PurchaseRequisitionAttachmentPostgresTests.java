package sm.domain.demo.procurement.purchaserequisition.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import cn.dev33.satoken.stp.StpUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSubmitForm;
import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.attachment.service.AttachmentTestSupport;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.datascope.DataScope;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.storage.FileStorageService;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseRequisitionAttachmentPostgresTests {
    private enum Change {
        CONFIRM, DELETE, REMARK
    }

    private static final long ID = -946100001L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(PurchaseRequisitionMapper.class,
            PurchaseRequisitionEntryMapper.class, AttachmentMapper.class, BizAttachmentMapper.class);
    private final FileStorageService storage = mock(FileStorageService.class);
    private PurchaseRequisitionTxService requisitions;
    private AttachmentService attachments;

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
        var session = database.session("mapper/sys/base/attachment/AttachmentMapper.xml");
        var mapper = session.getMapper(PurchaseRequisitionMapper.class);
        var scope = new PurchaseRequisitionDataScope((resource, action) -> new DataScope(false, true, Set.of(), 1L));
        attachments = AttachmentTestSupport.service(session, database.transaction.getTransactionManager(),
                new PurchaseRequisitionResourceRegistration(mapper, scope), 1L, storage);
        requisitions = new PurchaseRequisitionTxService(null, mapper,
                session.getMapper(PurchaseRequisitionEntryMapper.class), attachments, null, scope);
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

    private void submit() {
        var form = new PurchaseRequisitionSubmitForm();
        form.setId(ID);
        form.setVersion(0);
        form.setSubject("采购附件并发");
        form.setBizDate(LocalDate.now());
        var entry = new PurchaseRequisitionEntryForm();
        entry.setMaterialName("物料");
        entry.setUnit("件");
        entry.setQuantity(BigDecimal.ONE);
        form.setEntries(List.of(entry));
        requisitions.submit(form);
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
