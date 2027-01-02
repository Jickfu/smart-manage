package sm.domain.demo.office.leave.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillActionBatchForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class LeaveExchangePostgresTests extends BillConversionFixture {
    @BeforeAll
    static void migrate() {
        LeaveRoundsPostgresTests.migrate();
    }

    @Override
    protected void registerProviders() {
        session.getConfiguration().addMapper(LeaveMapper.class);
        session.getConfiguration().addMapper(LeaveAttachmentEntryMapper.class);
        var leaves = session.getMapper(LeaveMapper.class);
        var scope = new LeaveDataScope((resource, action) -> dataScope(1L, 1L, resource, action));
        var users = mock(UserReferenceReader.class);
        when(users.findByIds(List.of(1L))).thenReturn(Map.of(1L, new UserReference(1L, "U01", "申请人", "applicant", null, true)));
        context.registerBean(LeaveMapper.class, () -> leaves);
        context.registerBean(LeaveDataScope.class, () -> scope);
        context.registerBean(UserReferenceReader.class, () -> users);
        context.registerBean(LeaveWriter.class, () -> new LeaveWriter(leaves, session.getMapper(LeaveAttachmentEntryMapper.class), scope, user, (reference, input) -> "LEAVE-4F"));
        context.register(LocalValidatorFactoryBean.class, LeaveBillProvider.class);
    }

    @Test
    void codeLeaveStaysWithItsProviderInBothReleaseModes() {
        try (var login = mockStatic(StpUtil.class)) {
            var service = context.getBean(ApplicationReleaseService.class);
            for (var mode : ApplicationReleaseForm.Mode.values()) {
                var catalog = service.catalog(new ApplicationReleaseForm.Catalog("demo.office", mode));
                assertThat(catalog.items()).noneMatch(item -> "demo.office.leave".equals(item.key()));
            }
            assertThat(context.getBean(LeaveBillProvider.class)).isNotNull();
        }
    }

    @Test
    void codeLeaveRejectsDesignCommandsBeforeAnyServiceDispatch() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var runtime = context.getBean(BillRuntimeService.class);
            var command = new BillExecuteForm("demo.office.leave", 2, 1L, 1L, 1, "normalize");
            var batch = new BillActionBatchForm(command.objectKey(), 2, 1L, command.command(), "GROUP", List.of(new BillActionBatchForm.Item(1L, 1)));
            // 代码提供方只开放原生契约。即使管理员直接调用操作接口，也须在读取记录和派发处理器之前拒绝。
            assertThat(assertThrows(BizException.class, () -> runtime.previewAction(command)).getMsg()).contains("代码定义");
            assertThat(assertThrows(BizException.class, () -> runtime.execute(command)).getMsg()).contains("代码定义");
            assertThat(assertThrows(BizException.class, () -> runtime.previewBatch(batch)).getMsg()).contains("代码定义");
            assertThat(assertThrows(BizException.class, () -> runtime.executeBatch(batch)).getMsg()).contains("代码定义");
        });
    }

    @Test
    void importChecksPermissionsAndMakesOnlyTheApplicantsDraft() {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var exchange = context.getBean(BillExchangeService.class);
                var command = """
                        {"objectKey":"demo.office.leave","publishedVersion":2,"expectedOrgId":"1","layout":"IMPORT_TEMPLATE"}
                        """;
                var headers = List.of("业务日期", "请假类型", "请假开始时间", "请假结束时间", "请假天数", "请假事由");
                var rows = List.of(List.of("2030-04-01", "PERSONAL", "2030-04-02T09:00", "2030-04-02T18:00", "1.00", "请假导入测试"));
                var file = new MockMultipartFile("file", "请假.xlsx", BillExchangeService.XLSX, context.getBean(ExcelWorkbookService.class).write("数据", headers, rows));
                var request = UUID.randomUUID();
                var preview = exchange.importFile(command, request, file, true);
                assertThat(preview.errors()).isEmpty();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_leave WHERE number='LEAVE-4F'", Integer.class)).isZero();
                var result = exchange.importFile(command, request, file, false);
                assertThat(result.success()).isOne();
                assertThat(exchange.importFile(command, request, file, false)).isEqualTo(result);
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_leave WHERE number='LEAVE-4F' AND applicant_id=1 AND org_id=1 AND bill_status='A' AND current_instance_id IS NULL", Integer.class)).isOne();
                var id = jdbc.queryForObject("SELECT id FROM t_demo_leave WHERE number='LEAVE-4F'", Long.class);
                var lookup = context.getBean(LeaveBillProvider.class).resolveNumbers(new BillObjectRef("demo.office.leave", 2, "reason", List.of()), Set.of("LEAVE-4F", "ABSENT"));
                assertThat(lookup).containsExactlyEntriesOf(Map.of("LEAVE-4F", id));
                var form = new BillExchangeForm();
                form.setObjectKey("demo.office.leave");
                form.setPublishedVersion(2);
                form.setExpectedOrgId(1L);
                form.setIds(List.of(id));
                form.setLayout(DataExportLayout.EXPORT_TEMPLATE);
                exchange.export(form);
                var content = ArgumentCaptor.forClass(byte[].class);
                verify(context.getBean(FileArtifactGateway.class)).create(any(), any(), any(), content.capture(), any(), isNull());
                var exported = context.getBean(ExcelWorkbookService.class).read(content.getValue());
                assertThat(exported).singleElement().satisfies(line -> assertThat(line.values()).containsEntry("申请人", "U01").containsEntry("请假事由", "请假导入测试"));
                login.verify(() -> StpUtil.checkPermission(LeavePermission.EXPORT), org.mockito.Mockito.atLeastOnce());
                login.verify(() -> StpUtil.checkPermission(LeavePermission.IMPORT), org.mockito.Mockito.atLeastOnce());
                login.verify(() -> StpUtil.checkPermission(LeavePermission.SAVE), org.mockito.Mockito.atLeastOnce());
            });
        }
    }
}
