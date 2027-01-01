package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillWorkflowServices;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.service.BillReadinessService.Reference;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowReadiness;
import sm.system.workflow.WorkflowReadiness.Automatic;
import sm.system.workflow.WorkflowReadiness.Coverage;
import sm.system.workflow.WorkflowReadiness.TargetCheck;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BillWorkflowReadinessTests {
    private static final String SOURCE = "demo.office.travel";
    private static final String TARGET = "demo.office.expense";

    private final DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    private final BillWorkflowDispatcher dispatcher = mock(BillWorkflowDispatcher.class);
    private final BillObjectDefinitions definitions = mock(BillObjectDefinitions.class);
    private final BillWorkflowReadiness readiness = new BillWorkflowReadiness(beans.getBeanProvider(WorkflowReadiness.class), dispatcher, definitions);

    @Test
    void missingWorkflowBlocksRequiredDocumentsWithoutCallingServices() {
        assertThatThrownBy(readiness::requireAvailable).isInstanceOf(BizException.class).hasMessageContaining("未装配工作流");
        assertThatThrownBy(() -> readiness.verify(SOURCE, 1)).isInstanceOf(BizException.class).hasMessageContaining("未装配工作流");
        verifyNoInteractions(dispatcher, definitions);
    }

    @Test
    void inspectAndActivationBothRejectAnOutdatedTargetBoundToAnOlderService() {
        var workflow = mock(WorkflowReadiness.class);
        beans.registerSingleton("workflow", workflow);
        var service = new BusinessService("createExpense", "生成差旅报销", List.of(), null, true, true, "1");
        when(workflow.inspect(eq(SOURCE), eq(1), eq(12L), any())).thenAnswer(invocation -> route(service, invocation.getArgument(3, TargetCheck.class)));
        when(workflow.lockAndInspect(eq(SOURCE), eq(1), any())).thenAnswer(invocation -> route(service, invocation.getArgument(2, TargetCheck.class)));
        var provider = mock(BillWorkflowServices.class);
        when(dispatcher.require(SOURCE, 1, service)).thenReturn(provider);
        when(provider.validateSubmission(SOURCE, 1, service)).thenReturn(target(1));
        when(definitions.describeReference(SOURCE, TARGET, false)).thenReturn(target(2));
        when(definitions.describeReference(SOURCE, TARGET, true)).thenReturn(target(2));
        assertThatThrownBy(() -> readiness.inspect(SOURCE, 1, 12L)).isInstanceOf(BizException.class).hasMessageContaining("转换目标单据已变更");
        assertThatThrownBy(() -> readiness.verify(SOURCE, 1)).isInstanceOf(BizException.class).hasMessageContaining("转换目标单据已变更");
        verify(workflow).lockAndInspect(eq(SOURCE), eq(1), any());
        when(provider.validateSubmission(SOURCE, 1, service)).thenReturn(target(2));
        assertThat(readiness.inspect(SOURCE, 1, 12L).targets()).containsExactly(TARGET);
        readiness.verify(SOURCE, 1);
    }

    private static Coverage route(BusinessService service, TargetCheck checkTarget) {
        var node = new Automatic("适用", "节点", service.name(), service.code(), service.revision(), checkTarget.resolve(service));
        return new Coverage(1, false, List.of(node), List.of(), allowed -> allowed.contains(TARGET));
    }

    @Test
    void referencesInTheHeaderAndLinesShareOneCheckedDescriptor() {
        var code = mock(CodeBillCatalog.class);
        var mapper = mock(BillDesignMapper.class);
        var catalog = new BillObjectDefinitions(mapper, mock(BillDefinitionCodec.class), code);
        var target = new BillDescriptor(TARGET, "差旅报销", 1, "CODE", List.of(), List.of(), List.of(BillDescriptor.Operation.REFERENCE));
        when(code.find(TARGET)).thenReturn(Optional.of(target));
        when(mapper.codeAvailable(TARGET)).thenReturn(true);
        var ref = new BillObjectRef(TARGET, 1, null, List.of());
        var header = new Field("header", "header", "申请", "REFERENCE", "header_id", false, null, null, null, null, null, "BILL", null, ref);
        var line = new Field("line", "line", "申请", "REFERENCE", "line_id", true, null, null, null, null, null, "BILL", null, ref);
        var head = new Section("head", "head", "单头", "t_demo_request", List.of(header));
        var lines = new Section("lines", "lines", "明细", "t_demo_line", List.of(line));
        var model = new BillDefinitionForm(SOURCE, "申请", List.of(head, lines), null, List.of(), List.of("save", "submit"), List.of(), null);
        assertThat(catalog.checkedTargets(model, Map.of(), false).values()).containsExactly(target);
        verify(code).find(TARGET);
        verify(mapper).codeAvailable(TARGET);
    }

    @Test
    void onlyMandatoryHeaderReferencesCanBlockBeforeRowsAreKnown() {
        var ref = new BillObjectRef(TARGET, 1, null, List.of());
        var rules = mock(BillFieldRules.class);
        when(rules.submitRequired()).thenReturn(true);
        var optional = new Field("header", "header", "申请", "REFERENCE", "header_id", false, null, null, null, null, null, "BILL", rules, ref);
        var required = new Field("line", "line", "申请", "REFERENCE", "line_id", true, null, null, null, null, null, "BILL", null, ref);
        var head = new Section("head", "head", "单头", "t_demo_request", List.of(optional));
        var lines = new Section("lines", "lines", "明细", "t_demo_line", List.of(required));
        var model = new BillDefinitionForm(SOURCE, "申请", List.of(head, lines), null, List.of(), List.of("save", "submit"), List.of(), null);
        var reference = Reference.of(model, target(1));
        assertThat(reference.saveRequired()).isFalse();
        assertThat(reference.submitRequired()).isTrue();
    }

    private static BillDescriptor target(int version) {
        return new BillDescriptor(TARGET, "差旅报销", version, "METADATA", List.of(), List.of(), List.of());
    }
}
