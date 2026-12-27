package sm.domain.sys.scheduler.singleton.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import sm.domain.sys.scheduler.singleton.contract.SingletonTask;
import sm.domain.sys.scheduler.singleton.contract.SingletonTaskDefinition;
import sm.domain.sys.scheduler.singleton.converter.SingletonTaskConverter;
import sm.domain.sys.scheduler.singleton.model.form.SingletonCommandForm;
import sm.domain.sys.scheduler.singleton.model.form.SingletonListForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SingletonTaskServiceTests {
    @Test
    void missingImplementationAndReadOnlyTaskNeverReachControlTransaction() {
        var task = mock(SingletonTask.class);
        when(task.definition()).thenReturn(new SingletonTaskDefinition("test:fixed", "自动运行", "scheduler", "测试", false, true, 60));
        var transactions = mock(SingletonTaskTxService.class);
        var service = new SingletonTaskService(new SingletonTaskRegistry(List.of(task)), mock(SingletonTaskAccessor.class), transactions, mock(SingletonTaskConverter.class));
        var command = new SingletonCommandForm();
        command.setVersion(0);
        command.setRequested(false);
        for (String number : List.of("test:missing", "test:fixed")) {
            command.setNumber(number);
            assertEquals(ResultEnum.PARAM_ERROR.getCode(), assertThrows(BizException.class, () -> service.control(command)).getCode());
        }
        verifyNoInteractions(transactions);
    }

    @Test
    void rejectedControlDoesNotReportSuccess() {
        var accessor = mock(SingletonTaskAccessor.class);
        var transactions = new SingletonTaskTxService(accessor);
        var failure = assertThrows(BizException.class, () -> transactions.control("test:loop", 7, true));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
    }

    @Test
    void rejectsNonAdministratorBeforeReadingOrControllingTasks() {
        var registry = mock(SingletonTaskRegistry.class);
        var accessor = mock(SingletonTaskAccessor.class);
        var transactions = mock(SingletonTaskTxService.class);
        var converter = mock(SingletonTaskConverter.class);
        var currentUser = mock(CurrentUserContext.class);
        doThrow(new IllegalStateException("拒绝普通账号")).when(currentUser).checkAdministrator();
        var factory = new AspectJProxyFactory(new SingletonTaskService(registry, accessor, transactions, converter));
        factory.setProxyTargetClass(true);
        factory.addAspect(new AdministratorOnlyAspect(currentUser));
        SingletonTaskService service = factory.getProxy();
        assertThrows(IllegalStateException.class, () -> service.listPage(new SingletonListForm()));
        assertThrows(IllegalStateException.class, () -> service.detail("test:loop"));
        assertThrows(IllegalStateException.class, () -> service.events("test:loop"));
        assertThrows(IllegalStateException.class, () -> service.control(new SingletonCommandForm()));
        verifyNoInteractions(registry, accessor, transactions, converter);
    }

    @Test
    void duplicateTaskIdentityFailsAndBusinessValidationPrecedesControlWrite() {
        var task = mock(SingletonTask.class);
        when(task.definition()).thenReturn(new SingletonTaskDefinition("test:loop", "循环测试", "scheduler", "测试", true, false, 60));
        assertThrows(IllegalStateException.class, () -> new SingletonTaskRegistry(List.of(task, task)));
        var transactions = mock(SingletonTaskTxService.class);
        var service = new SingletonTaskService(new SingletonTaskRegistry(List.of(task)), mock(SingletonTaskAccessor.class), transactions, mock(SingletonTaskConverter.class));
        var command = new SingletonCommandForm();
        command.setNumber("test:loop");
        command.setVersion(0);
        command.setRequested(true);
        doThrow(new IllegalStateException("业务配置未就绪")).when(task).validateControl(true);
        assertThrows(IllegalStateException.class, () -> service.control(command));
        verifyNoInteractions(transactions);
    }
}
