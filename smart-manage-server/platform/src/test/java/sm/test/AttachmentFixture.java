package sm.test;

import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStorageServiceFactory;

import static org.mockito.Mockito.mock;

/** 单据与方案测试使用真实附件状态和授权链，无须在验证机写入物理文件。 */
public final class AttachmentFixture {
    private AttachmentFixture() {
    }

    public static void register(AnnotationConfigApplicationContext context, SqlSessionTemplate session, CurrentOperatorProvider operator) {
        context.registerBean(AttachmentMapper.class, () -> session.getMapper(AttachmentMapper.class));
        context.registerBean(BizAttachmentMapper.class, () -> session.getMapper(BizAttachmentMapper.class));
        context.registerBean(CurrentOperatorProvider.class, () -> operator);
        context.registerBean(SessionCredentialGuard.class, () -> mock(SessionCredentialGuard.class));
        context.registerBean(FileStorageServiceFactory.class, () -> mock(FileStorageServiceFactory.class));
        if (context.getBeanFactory().getBeanNamesForType(UserReferenceReader.class).length == 0) {
            context.registerBean(UserReferenceReader.class, () -> mock(UserReferenceReader.class));
        }
        context.scan(AttachmentService.class.getPackageName());
    }

    public static void upload(JdbcTemplate jdbc, String key, long id, String name, String remark) {
        jdbc.update("""
                INSERT INTO t_sys_attachment(id,original_name,storage_type,object_key,status,upload_session_id,expires_at,create_user,mime_type)
                VALUES (?,?,'LOCAL',?,'TEMP',?,now()+interval '1 day',1,'application/pdf')
                """, id, name, "sample/" + id + ".pdf", "session-" + id);
        jdbc.update("""
                INSERT INTO t_sys_biz_attachment(id,attachment_id,biz_type,remark) VALUES (?,?,?,?)
                """, id, id, key, remark);
    }
}
