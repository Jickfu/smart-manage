package sm.domain.sys.base.attachment.service;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.attachment.contract.AttachmentPromoteCommand;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceRegistry;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class AttachmentOwnershipPostgresTests {
    private static final long ID = -945920001L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(AttachmentMapper.class, BizAttachmentMapper.class);
    private AttachmentWriter writer;
    private AttachmentTxService service;

    @BeforeEach
    void prepare() throws Exception {
        var session = database.session();
        var mapper = session.getMapper(AttachmentMapper.class);
        var mappings = session.getMapper(BizAttachmentMapper.class);
        writer = new AttachmentWriter(mapper, mappings);
        service = new AttachmentTxService(mapper, mappings, writer, mock(BusinessResourceRegistry.class));
        database.jdbc.update("""
                INSERT INTO t_sys_attachment(id,original_name,storage_type,object_key,status,upload_session_id,expires_at)
                VALUES (?,'example','LOCAL','example','TEMP','session',now()+interval '1 day')
                """, ID);
        database.jdbc.update("""
                INSERT INTO t_sys_biz_attachment(id,attachment_id,biz_type,remark) VALUES (?,?,'test','临时备注')
                """, ID, ID);
    }

    @AfterEach
    void cleanUp() {
        database.jdbc.update("DELETE FROM t_sys_biz_attachment WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_attachment WHERE id=?", ID);
    }

    @Test
    void onlyOneOwnerCanConfirmAndLateCleanupDoesNotDeleteActiveFile() throws Exception {
        database.verifyContention(() -> writer.promote(command("first")),
                () -> assertThrows(BizException.class, () -> writer.promote(command("second"))));
        database.transaction.executeWithoutResult(status -> {
            writer.promote(command("first"));
            assertThrows(BizException.class, () -> writer.markPendingDelete(ID, "TEMP"));
            assertNull(service.markForCleanup(ID));
            service.updateRemark(ID, ID, "", "ACTIVE");
        });
        assertEquals("first", database.jdbc.queryForObject("""
                SELECT mapping.biz_id FROM t_sys_attachment attachment
                JOIN t_sys_biz_attachment mapping ON mapping.attachment_id=attachment.id
                WHERE attachment.id=? AND attachment.status='ACTIVE' AND attachment.upload_session_id IS NULL
                  AND attachment.expires_at IS NULL AND mapping.remark IS NULL
                """, String.class, ID));
    }

    @Test
    void aggregateFailureRollsBackConfirmation() {
        assertThrows(IllegalStateException.class, () -> database.transaction.executeWithoutResult(status -> {
            writer.promote(command("first"));
            throw new IllegalStateException("主单据写入失败");
        }));
        assertEquals("TEMP", database.jdbc.queryForObject("SELECT status FROM t_sys_attachment WHERE id=?", String.class, ID));
        assertNull(database.jdbc.queryForObject("SELECT biz_id FROM t_sys_biz_attachment WHERE id=?", String.class, ID));
    }

    private AttachmentPromoteCommand command(String document) {
        var command = new AttachmentPromoteCommand();
        command.setAttachmentIds(List.of(ID));
        command.setBizType("test");
        command.setBizId(document);
        return command;
    }
}
