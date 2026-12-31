package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.attachment.contract.AttachmentReference;
import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.model.form.BillApprovalForm;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.exception.BizException;
import sm.system.resource.BusinessResourceAction;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowSubmission;
import sm.test.AttachmentFixture;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 实际发布、附件映射和单据写入共用数据库事务，审批引擎仅替换轮次回执和参与人判断。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillAttachmentPostgresTests extends BillConversionFixture {
    private static final String KEY = "sys.base.travel_files";
    private static final long FIRST = 920500101L;
    private static final long SECOND = 920500102L;
    private static final String MODEL = """
            {"definition":{"objectKey":"sys.base.travel_files","name":"行程计划",
             "entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_travel_files","fields":[
               {"id":"reason","key":"reason","column":"reason","name":"事由","type":"TEXT"}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
               {"id":"reasonInput","type":"Field","fieldId":"reason"}]}]},
             "operations":["save","submit","delete"],"listFields":["reason"],"plugins":[],
             "attachments":{"title":"行程材料","requiredOnSubmit":true,"maxCount":1,"showUploader":true,
                "showTime":true,"allowRemark":true,"collapsed":false}}}
            """;
    private final WorkflowSubmission workflow = mock(WorkflowSubmission.class);

    @Override
    protected void registerProviders() {
        context.registerBean(WorkflowSubmission.class, () -> workflow);
    }

    private BillSaveForm command(Long id, Integer version, List<Long> files) {
        var sessions = files != null && !files.isEmpty() ? Map.of(files.getFirst(), "session-" + files.getFirst()) : null;
        return new BillSaveForm(KEY, 1, 1L, id, version, LocalDate.of(2030, 1, 2), Map.of("reason", "出差"), Map.of(), UUID.randomUUID(), null, null, files, sessions);
    }

    @Test
    void failedApprovalRollsBackThePromotedFilesAndNewDocument() {
        when(workflow.submit(org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("审批启动失败"));
        database.transaction.executeWithoutResult(status -> {
            publishDesign(MODEL, true);
            AttachmentFixture.upload(jdbc, KEY, FIRST, "计划.pdf", null);
            var bills = context.getBean(BillRuntimeService.class);
            assertThat(status.isRollbackOnly()).isFalse();
            assertThatThrownBy(() -> bills.submit(command(null, null, List.of(FIRST)))).isInstanceOf(IllegalStateException.class).hasMessage("审批启动失败");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_attachment WHERE object_key=?", Integer.class, KEY)).isOne();
            assertThat(status.isRollbackOnly()).isTrue();
            status.setRollbackOnly();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_attachment WHERE object_key=?", Integer.class, KEY)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_biz_attachment WHERE biz_type=?", Integer.class, KEY)).isZero();
        assertThat(jdbc.queryForObject("SELECT to_regclass('t_sys_travel_files')", String.class)).isNull();
    }

    @Test
    void withdrawalKeepsOnlyTheReferencedFilesAndRechecksAccessForEveryRound() {
        var submitted = ArgumentCaptor.forClass(WorkflowSubmission.Command.class);
        when(workflow.submit(submitted.capture())).thenReturn(51L, 52L);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(MODEL, true);
            AttachmentFixture.upload(jdbc, KEY, FIRST, "计划.pdf", "初次提交");
            AttachmentFixture.upload(jdbc, KEY, SECOND, "新计划.pdf", "更新后提交");
            var bills = context.getBean(BillRuntimeService.class);
            var files = context.getBean(AttachmentService.class);
            var id = Long.valueOf(bills.submit(command(null, null, List.of(FIRST))));
            var provider = context.getBean(WorkflowBusinessCatalog.class).find(KEY).orElseThrow();
            var query = new BillCommandForm(KEY, 1, id, null);
            provider.completed(id, 51L, WorkflowBusiness.Outcome.WITHDRAWN);
            var draft = bills.detail(query);
            assertThat(draft.retainedAttachmentIds()).containsExactly(FIRST);
            assertThatThrownBy(() -> files.updateRemark(FIRST, FIRST, "覆盖", null)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> files.delete(FIRST, null)).isInstanceOf(BizException.class);
            bills.submit(command(id, draft.version(), List.of(SECOND)));
            var current = bills.detail(query);
            assertThat(current.attachments()).extracting(AttachmentReference::getId).containsExactly(SECOND);
            assertThat(current.retainedAttachmentIds()).containsExactly(SECOND);
            assertThat(files.requirePreviewableAttachment(SECOND, null).getId()).isEqualTo(SECOND);
            when(workflow.snapshot(KEY, id, 51L)).thenReturn(submitted.getAllValues().getFirst().snapshot());
            var previous = bills.approvalDetail(new BillApprovalForm(KEY, id, 51L)).record().attachments();
            assertThat(previous).extracting(AttachmentReference::getRemark).containsExactly("初次提交");
            assertThat(previous.getFirst().getUploadSessionId()).isNull();
            when(workflow.canReadAny(KEY, id, List.of(52L))).thenReturn(true);
            assertThatThrownBy(() -> files.requirePreviewableAttachment(FIRST, null)).isInstanceOf(BizException.class);
            when(workflow.canReadAny(KEY, id, List.of(51L))).thenReturn(true);
            when(user.isAdministrator()).thenReturn(false);
            assertThat(files.requireDownloadableAttachment(FIRST, null).getId()).isEqualTo(FIRST);
            when(workflow.canReadAny(KEY, id, List.of(52L))).thenReturn(false);
            assertThatThrownBy(() -> files.requireDownloadableAttachment(SECOND, null)).isInstanceOf(BizException.class);
        });
    }

    @Test
    void preflightCannotRemoveTheOnlyRouteToHistoricalAttachments() {
        when(workflow.submit(org.mockito.ArgumentMatchers.any())).thenReturn(91L);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(MODEL, true);
            AttachmentFixture.upload(jdbc, KEY, FIRST, "出差计划.pdf", null);
            var bills = context.getBean(BillRuntimeService.class);
            var id = Long.valueOf(bills.submit(command(null, null, List.of(FIRST))));
            context.getBean(WorkflowBusinessCatalog.class).find(KEY).orElseThrow().completed(id, 91L, WorkflowBusiness.Outcome.REJECTED);
            var query = new BillCommandForm(KEY, 1, id, null);
            bills.save(command(id, bills.detail(query).version(), List.of()));
            assertThat(bills.detail(query).attachments()).isEmpty();

            var delivery = context.getBean(BillDelivery.class);
            var definition = delivery.export(KEY).definition();
            assertThat(delivery.plan(KEY, definition, Map.of()).publicationIssues()).isEmpty();
            var next = (tools.jackson.databind.node.ObjectNode) json.readTree(definition);
            next.remove("attachments");
            var plan = delivery.plan(KEY, next.toString(), Map.of());
            assertThat(plan.publicationIssues()).singleElement().asString().contains("不能移除附件面板");

            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(KEY, null, null));
            var draft = designs.save(new BillDesignForm(null, current.version(), BillDeliveryDefinition.read(next.toString())));
            var release = new BillDesignForm(KEY, draft.version(), null);
            assertThatThrownBy(() -> designs.plan(release)).isInstanceOf(BizException.class).hasMessageContaining("不能移除附件面板");
            assertThatThrownBy(() -> designs.publish(release)).isInstanceOf(BizException.class).hasMessageContaining("不能移除附件面板");
        });
    }

    @Test
    void omissionPreservesAndClearingRemovesUnretainedFilesWithoutBypassingSubmissionRules() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(MODEL, false);
            AttachmentFixture.upload(jdbc, KEY, FIRST, "计划.pdf", null);
            var bills = context.getBean(BillRuntimeService.class);
            var creation = command(null, null, List.of(FIRST));
            var id = Long.valueOf(bills.save(creation));
            assertThat(bills.save(creation)).isEqualTo(id.toString());
            var query = new BillCommandForm(KEY, 1, id, null);
            var draft = bills.detail(query);
            bills.save(command(id, draft.version(), null));
            var updated = bills.detail(query);
            assertThat(updated.attachments()).extracting(AttachmentReference::getId).containsExactly(FIRST);
            var registry = context.getBean(BusinessResourceRegistry.class);
            assertThatThrownBy(() -> registry.requireAllowed(KEY, id.toString(), BusinessResourceAction.ATTACH)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> bills.save(command(null, null, List.of(FIRST)))).isInstanceOf(BizException.class);
            bills.save(command(id, updated.version(), List.of()));
            var cleared = bills.detail(query);
            assertThat(cleared.attachments()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT status FROM t_sys_attachment WHERE id=?", String.class, FIRST)).isEqualTo("PENDING_DELETE");
            assertThatThrownBy(() -> bills.submit(command(id, cleared.version(), null))).isInstanceOf(BizException.class).hasMessageContaining("行程材料");
        });
    }
}
