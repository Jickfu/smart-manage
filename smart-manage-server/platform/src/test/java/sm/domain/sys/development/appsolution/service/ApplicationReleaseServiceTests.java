package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.common.PublicationLimits;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ApplicationReleaseServiceTests {
    @Test
    void invalidSummaryOrNestedMappingCannotBreakThePlanList() {
        var choice = new Choice(Kind.BILL, "demo.office.travel", Action.COPY, "demo.copy.travel", Map.of("header", "bad\0table"));
        assertThatThrownBy(() -> SolutionChecks.releasePlan(new ApplicationReleaseForm(null, null, "demo.office", Mode.COPY, "demo.copy", "差旅", List.of(choice))))
                .isInstanceOf(BizException.class).hasMessageContaining("表名");
        assertThatThrownBy(() -> SolutionChecks.releasePlan(new ApplicationReleaseForm(null, null, "demo.office", Mode.COPY, "demo.copy", "差\0旅", List.of(choice))))
                .isInstanceOf(BizException.class).hasMessageContaining("应用名称");
    }

    @Test
    void lockingFailuresKeepTheOriginalRequestWhenTheReceiptIsStillPending() {
        var tx = mock(ApplicationReleaseTxService.class);
        var service = new ApplicationReleaseService(mock(ReleasePlanStore.class), mock(ReleaseCatalog.class), tx);
        var form = new ApplicationReleaseForm.Execute(1L, 2, UUID.randomUUID().toString());
        var busy = new CannotAcquireLockException("数据库锁详情");
        var receipt = mock(ApplicationReleaseVO.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            when(tx.execute(eq(form), any())).thenThrow(busy);
            when(tx.failure(eq(form), any(), eq(PublicationLimits.LOCK_MESSAGE))).thenReturn(receipt).thenThrow(busy);
            assertThat(service.execute(form)).isSameAs(receipt);
            assertThatThrownBy(() -> service.execute(form)).isInstanceOf(BizException.class)
                    .hasMessageContaining("原请求号").hasMessageNotContaining("数据库锁详情");
        }
    }

    @Test
    void unexpectedWriteFailureReturnsASanitizedReceiptButDenialRemainsAnAuthorizationError() {
        var tx = mock(ApplicationReleaseTxService.class);
        var service = new ApplicationReleaseService(mock(ReleasePlanStore.class), mock(ReleaseCatalog.class), tx);
        var form = new ApplicationReleaseForm.Execute(1L, 2, UUID.randomUUID().toString());
        var denied = new SaTokenException("无权限");
        var receipt = mock(ApplicationReleaseVO.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            when(tx.execute(eq(form), any())).thenThrow(new IllegalStateException("内部错误详情")).thenThrow(denied);
            when(tx.failure(eq(form), any(), anyString())).thenReturn(receipt);
            assertThat(service.execute(form)).isSameAs(receipt);
            verify(tx).failure(eq(form), any(), org.mockito.ArgumentMatchers.argThat(message -> !message.contains("内部错误详情")));
            assertThatThrownBy(() -> service.execute(form)).isSameAs(denied);
            verify(tx, org.mockito.Mockito.times(2)).execute(eq(form), any());
            verifyNoMoreInteractions(tx);
        }
    }
}
