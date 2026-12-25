package sm.domain.workflow.process.flow.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.system.exception.BizException;
import sm.system.security.authorization.AdministratorOnlyAspect;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowBusiness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static sm.domain.workflow.process.flow.service.FlowRules.Vote;
import static sm.domain.workflow.process.flow.service.FlowRules.read;
import static sm.domain.workflow.process.flow.service.FlowRules.vote;

class FlowRulesTests {
    static final String MODEL = """
            {"nodes":[{"x":0,"y":60,"id":"start","type":"start","name":"开始"},
            {"x":200,"y":60,"id":"verify","type":"approval","name":"部门会审","mode":"RATIO","numerator":2,"denominator":3,"userIds":["101","102","103"]},
            {"x":400,"y":60,"id":"long","type":"message","name":"通知","message":"已完成会审"},
            {"x":600,"y":60,"id":"end","type":"end","name":"结束"}],
            "edges":[{"id":"first","source":"start","target":"verify"},
            {"id":"other","label":"其他","source":"verify","target":"long","priority":1,"condition":{"logic":"AND","rules":[{"field":"days","operator":"GT","value":"3"}]}},
            {"id":"short","source":"verify","target":"end","isDefault":true},
            {"id":"last","source":"long","target":"end"}]}
            """;
    @Test
    void onePathWithTypedDecimalAndExplicitFallback() {
        var provider = mock(WorkflowBusiness.class);
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER));
        var graph = new FlowGraph(provider, MODEL);
        assertEquals(new java.math.BigDecimal("2.00"), graph.initial(Map.of("days", "2.00")).get("days"));
        assertThrows(BizException.class, () -> graph.initial(Map.of("days", "bad")));
        assertThrows(BizException.class, () -> graph.initial(Map.of("private", "ignored")));
        var stored = FlowRules.variables(FlowRules.write(graph.initial(Map.of("days", "100.00"))));
        assertEquals("other", graph.next("verify", stored).path("id").asText());
        assertEquals(List.of("first", "short"), graph.simulate(Map.of("days", "3.000")).getEdgeIds());
        assertEquals(List.of("first", "other", "last"), graph.simulate(Map.of("days", "3.00000000000000001")).getEdgeIds());
        assertThrows(BizException.class, () -> graph.simulate(Map.of()));
        assertThrows(BizException.class, () -> new FlowGraph(provider, MODEL.replace("approval", "manual")));
        assertThrows(BizException.class, () -> new FlowGraph(provider, MODEL.replace("\"source\":\"long\",\"target\":\"end\"", "\"source\":\"long\",\"target\":\"verify\"")));
        when(provider.requiredAction()).thenReturn("createExpense");
        assertThrows(BizException.class, () -> new FlowGraph(provider, MODEL));
    }

    @Test
    void draftIsReloadableEvenBeforeAllBusinessPropertiesAreSet() {
        FlowGraph.validateStructure(MODEL.replace("\"userIds\":[\"101\",\"102\",\"103\"]", "\"userIds\":[]"));
        for (String invalid : List.of(
                MODEL.replace("\"first\"", "\"verify\""),
                MODEL.replace("\"nodes\":", "\"variables\":[null],\"nodes\":"),
                MODEL.replace("\"condition\":", "\"condition\":null,\"unused\":"),
                MODEL.replace("\"rules\":", "\"rules\":false,\"unused\":"),
                MODEL.replace("\"field\":\"days\"", "\"field\":{}"),
                MODEL.replace("\"x\":0,", ""),
                MODEL.replace("\"first\"", "1"),
                MODEL.replace("\"source\":\"start\"", "\"source\":\"start\",\"sourcePort\":\"missing\""),
                MODEL.replace("\"source\":\"start\"", "\"source\":\"start\",\"vertices\":[{\"x\":1,\"y\":false}]"))) {
            assertThrows(BizException.class, () -> FlowGraph.validateStructure(invalid));
        }
        String script = MODEL.replace("\"type\":\"message\"", "\"type\":\"script\",\"script\":\"return true;\"");
        var node = read(FlowGraph.withoutScriptSource(script)).path("nodes").get(2);
        assertEquals("script", node.path("type").asText());
        assertEquals("通知", node.path("name").asText());
        org.junit.jupiter.api.Assertions.assertFalse(node.has("script"));
    }

    @Test
    void sensitiveOperationsRejectNonAdministratorsBeforeAnyAccess() {
        var current = mock(CurrentUserContext.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("拒绝普通账号")).when(current).checkAdministrator();
        var aspect = new AdministratorOnlyAspect(current);
        var service = new AspectJProxyFactory(new DesignService(null, null, null, current, null, null, null, null, null, null, null, null));
        service.addAspect(aspect);
        DesignService design = service.getProxy();
        assertThrows(IllegalStateException.class, () -> design.tryScript(null));
        assertThrows(IllegalStateException.class, () -> design.authorize(null));

        var secured = new AspectJProxyFactory(new FlowPrivilegeService());
        secured.addAspect(aspect);
        FlowPrivilegeService privileged = secured.getProxy();
        assertThrows(IllegalStateException.class, () -> privileged.reviewDraft(MODEL));
        assertThrows(IllegalStateException.class, () -> privileged.approvePublication(null, MODEL, null, null));
        assertThrows(IllegalStateException.class, () -> privileged.reviewRelease(null, null, false));
    }

    @Test
    void selectableBusinessesUseExplicitFeaturePathAndServerSidePaging() {
        var catalog = mock(FeaturePathReader.class);
        var paths = List.of(new FeaturePath(1L, "演示", 1, 2L, "办公", 2, 3L, "demo/office/apply", "申请", 3));
        when(catalog.findVisiblePaths(Set.of("demo/office/apply"))).thenReturn(paths);
        var first = mock(WorkflowBusiness.class);
        var second = mock(WorkflowBusiness.class);
        when(first.key()).thenReturn("travel");
        when(first.name()).thenReturn("出差单");
        when(second.key()).thenReturn("leave");
        when(second.name()).thenReturn("请假单");
        when(first.featureKey()).thenReturn("demo/office/apply");
        when(second.featureKey()).thenReturn("demo/office/apply");
        var service = new DesignService(null, null, null, null, new BusinessDirectory(List.of(first, second)), null, null, null, null, null, catalog, null);
        var form = new FlowPageForm();
        form.setKeyword("办公");
        form.setPageSize(1);
        form.setPageNum(2);
        var page = service.businessPage(form);
        assertEquals(2, page.getTotal());
        assertEquals("travel", page.getRecords().getFirst().getKey());
        assertEquals("申请", page.getRecords().getFirst().getFeatureName());
        form.setPageNum(1);
        form.setBusinessTypes(List.of("leave"));
        form.setKeyword("LEAVE");
        assertEquals(List.of("leave"), service.businessPage(form).getRecords().stream().map(BusinessVO::getKey).toList());
        form.setBusinessTypes(List.of());
        assertEquals(0, service.businessPage(form).getTotal());
    }

    @Test
    void votesHaveDifferentClosureRules() {
        var first = read("{\"mode\":\"FIRST\"}");
        var any = read("{\"mode\":\"ANY\"}");
        var all = read("{\"mode\":\"ALL\"}");
        var ratio = read(MODEL).path("nodes").get(1);
        assertEquals(Vote.REJECT, vote(first, 3, 0, 1));
        assertEquals(Vote.REJECT, vote(all, 3, 0, 1));
        assertEquals(Vote.WAIT, vote(any, 3, 0, 1));
        assertEquals(Vote.PASS, vote(any, 3, 1, 1));
        assertEquals(Vote.REJECT, vote(any, 3, 0, 3));
        assertEquals(Vote.WAIT, vote(ratio, 3, 1, 1));
        assertEquals(Vote.PASS, vote(ratio, 3, 2, 1));
        assertEquals(Vote.REJECT, vote(ratio, 3, 0, 2));
        assertThrows(BizException.class, () -> vote(all, 0, 0, 0));
    }

    @Test
    void highestPriorityMustBeUnique() {
        var higher = new BindingEntity();
        higher.setPriority(100);
        var lower = new BindingEntity();
        lower.setPriority(80);
        assertEquals(higher, SubmissionService.choose(List.of(lower, higher, lower)));
        assertThrows(BizException.class, () -> SubmissionService.choose(List.of(higher, lower, higher)));
        assertThrows(BizException.class, () -> SubmissionService.choose(List.of()));
    }

    @Test
    void applicantControlledFieldsCannotSelectApprovers() {
        var provider = mock(WorkflowBusiness.class);
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER, "destination", WorkflowBusiness.FieldType.TEXT));
        String variable = MODEL.replace("\"userIds\":[\"101\",\"102\",\"103\"]", "\"participantVariable\":\"person\"");
        String trusted = variable.replace("\"nodes\":", "\"variables\":[{\"key\":\"person\",\"type\":\"TEXT\"}],\"nodes\":");
        var graph = new FlowGraph(provider, trusted);
        assertThrows(BizException.class, () -> graph.initial(Map.of("person", "101")));
        assertThrows(BizException.class, () -> new FlowGraph(provider, variable.replace("person", "destination")));
        assertThrows(BizException.class, () -> new FlowGraph(provider, trusted.replace("\"type\":\"TEXT\"", "\"type\":\"TEXT\",\"source\":\"destination\"")));
        assertThrows(BizException.class, () -> new FlowGraph(provider, trusted.replace("\"type\":\"message\"", "\"type\":\"manual\",\"output\":\"person\",\"userIds\":[\"102\"]")));
    }

    @Test
    void previewAllowsIncompleteDraftButCannotRequestBusinessWrites() {
        var provider = mock(WorkflowBusiness.class);
        when(provider.conditionFields()).thenReturn(Map.of("days", WorkflowBusiness.FieldType.NUMBER));
        when(provider.requiredAction()).thenReturn("createExpense");
        var draft = """
                {"nodes":[{"id":"trial","type":"script","script":"return variables.days === 4;","action":"createExpense"}],"edges":[]}
                """;
        var runner = new ScriptRunner();
        assertEquals("true", FlowGraph.tryScript(provider, draft, "trial", Map.of("days", "4"), runner));
        assertThrows(BizException.class, () -> FlowGraph.tryScript(provider, draft, "unknown", Map.of(), runner));
        assertThrows(BizException.class, () -> FlowGraph.tryScript(provider, draft, "trial", Map.of("private", "4"), runner));
        assertThrows(BizException.class, () -> FlowGraph.tryScript(provider, draft.replace("createExpense", "other"), "trial", Map.of(), runner));
        org.mockito.Mockito.verify(provider, org.mockito.Mockito.never()).executeAction(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void isolatedScriptCannotAccessApplicationOrHost() {
        var runner = new ScriptRunner();
        assertEquals("100", FlowRules.number(runner.evaluate("return 100;", "{}")).toPlainString());
        assertEquals(Boolean.TRUE, runner.evaluate("return variables.days > 3 && typeof app === 'undefined' && typeof Java === 'undefined';", "{\"days\":4}"));
        assertThrows(BizException.class, () -> runner.evaluate("return app.getService('userService');", "{}"));
        assertThrows(BizException.class, () -> runner.evaluate("variables.entries[0].amount=1;return true;", "{\"entries\":[{\"amount\":2}]}"));
        assertThrows(BizException.class, () -> runner.evaluate("while(true){}", "{}"));
    }
}
