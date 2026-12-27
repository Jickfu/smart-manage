package sm.domain.sys.base.attachment.service;

import java.util.List;

import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.attachmentconfig.service.AttachmentConfigService;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.security.SessionCredentialGuard;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStorageService;
import sm.system.storage.FileStorageServiceFactory;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 跨模块并发测试使用真实附件事务、授权器及映射，只替换外部存储、登录上下文和展示信息。 */
public final class AttachmentTestSupport {
    private AttachmentTestSupport() {
    }

    public static AttachmentService service(SqlSessionTemplate session, PlatformTransactionManager manager,
            BusinessResourceRegistration registration, Long userId, FileStorageService storage) {
        var mapper = session.getMapper(AttachmentMapper.class);
        var mappings = session.getMapper(BizAttachmentMapper.class);
        var config = mock(AttachmentConfigService.class);
        var registry = new BusinessResourceRegistry(List.of(registration), config);
        var writer = new AttachmentWriter(mapper, mappings);
        var proxy = new ProxyFactory(new AttachmentTxService(mapper, mappings, writer, registry));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(new TransactionInterceptor(manager, new AnnotationTransactionAttributeSource()));
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(userId);
        var factory = mock(FileStorageServiceFactory.class);
        when(factory.getService("LOCAL")).thenReturn(storage);
        return new AttachmentService(mapper, mappings, factory, (AttachmentTxService) proxy.getProxy(), writer, registry,
                operator, mock(UserReferenceReader.class), mock(SessionCredentialGuard.class));
    }
}
