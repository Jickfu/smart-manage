package sm.domain.sys.development.appworkspace.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.contract.SolutionSnapshots;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.appworkspace.contract.WorkspaceFlows;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceCompareForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceExtensionsForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceRelationForm;
import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billconversion.model.vo.ConversionPluginVO;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillHistoryService;
import sm.domain.sys.development.billdesign.service.BillObjectCatalogService;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkspaceInsightPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(WorkspaceGroupMapper.class);
    private static final String APP = "verifyinsight.trips";

    @Test
    void comparesPublishedConsumersEvenWhenTheirLocalDraftHasRemovedTheDependency() throws Exception {
        var directory = new WorkspaceDirectory(database.jdbc, database.session().getMapper(WorkspaceGroupMapper.class));
        var objects = mock(BillObjectCatalogService.class);
        var access = mock(WorkspaceAccess.class);
        when(access.allowed("DESIGN", false)).thenReturn(true);
        when(access.allowed("DESIGN", true)).thenReturn(true);
        when(access.allowed("RULE", true)).thenReturn(true);
        var solutions = mock(SolutionSnapshots.class);
        var json = JsonMapper.builder().build();
        var snapshots = new WorkspaceSnapshots(database.jdbc, json, access, directory, solutions, objects);
        var resources = new WorkspaceResources(access, directory, new WorkspaceProjection(database.jdbc, access, objects));
        var conversions = mock(BillConversionService.class);
        var extensions = new WorkspaceExtensions(mock(BillDesignService.class), conversions, access, new WorkspaceFormulaBindings(new DefaultFormulaCatalog(), json));
        var histories = mock(BillHistoryService.class);
        var history = new BillHistoryVO(3, 1, List.of(), List.of(new BillHistoryVO.Entry(1, "项目", "发布人", null, "设计发布", List.of())));
        when(histories.history(APP + ".project")).thenReturn(history);
        var service = new WorkspaceInsightService(directory, resources, snapshots, extensions, histories);

        try (var permissions = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                database.jdbc.update("INSERT INTO t_sys_domain(id,number,name) VALUES (-9480300,'verifyinsight','分析领域')");
                database.jdbc.update("INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES (-9480301,-9480300,'trips','差旅应用','app')");
                database.jdbc.update("""
                    INSERT INTO t_sys_feature(id,feature_key,app_id,default_name,source) VALUES
                      (-9480302,'verifyinsight/trips/project',-9480301,'项目','PLUGIN'),
                      (-9480303,'verifyinsight/trips/travel',-9480301,'申请','PLUGIN')
                    """);
                database.jdbc.update("""
                    INSERT INTO t_sys_bill_design(id,object_key,name,draft,published_version,feature_id,create_user,update_user) VALUES
                      (-9480304,'verifyinsight.trips.project','项目','{"definition":{"masterData":{"lookupFields":[]},"entities":[{"fields":[{"id":"limit","type":"DECIMAL"}]}]}}',1,-9480302,1,1),
                      (-9480305,'verifyinsight.trips.travel','申请','{"definition":{"entities":[]}}',1,-9480303,1,1)
                    """);
                database.jdbc.update("""
                    INSERT INTO t_sys_bill_release(id,design_id,published_version,name,definition,create_user) VALUES
                      (-9480306,-9480304,1,'项目','{"definition":{"masterData":{"lookupFields":["limit"]},"entities":[{"fields":[{"id":"limit","type":"DECIMAL"}]}]}}',1),
                      (-9480307,-9480305,1,'申请','{"definition":{"entities":[{"fields":[{"id":"project","name":"项目","objectRef":{"objectKey":"verifyinsight.trips.project","version":1,"properties":[{"id":"field:limit","type":"DECIMAL"}]}}]}],"plugins":[{"id":"trim","key":"trimText","event":"save.beforeWrite","enabled":true,"bindings":{"text":"reason"}}]}}',1)
                    """);
                database.jdbc.update("""
                    INSERT INTO t_sys_bill_conversion(id,number,name,source_key,target_key,source_version,target_version,draft,published_version,create_user,update_user)
                    VALUES (-9480308,'insightRule','转换','verifyinsight.trips.travel','verifyinsight.trips.expense',1,1,'{}',1,1,1)
                    """);
                database.jdbc.update("""
                    INSERT INTO t_sys_bill_conversion_release(id,rule_id,published_version,name,definition,create_user)
                    VALUES (-9480309,-9480308,1,'转换','{"rule":{"source":{"objectKey":"verifyinsight.trips.travel","version":1},"target":{"objectKey":"verifyinsight.trips.expense","version":1}}}',1)
                    """);

                var reference = new WorkspaceRelationForm(APP, "BILL", "-9480304");
                var compared = service.compare(new WorkspaceCompareForm(reference, null, null));
                assertEquals(List.of("DRAFT", "1"), compared.versions());
                assertEquals(history, compared.history());
                assertEquals("删除", compared.changes().getFirst().type());
                assertEquals(2, compared.relations().size());
                assertEquals("阻断", compared.relations().getFirst().severity());
                assertEquals("insightRule", compared.relations().getLast().resource().number());
                assertTrue(service.compare(new WorkspaceCompareForm(reference, "1", "1")).changes().isEmpty());
                assertThrows(BizException.class, () -> service.compare(new WorkspaceCompareForm(reference, "2", "1")));
                assertTrue(service.extensions(new WorkspaceExtensionsForm(APP, true)).bindings().isEmpty());
                var binding = service.extensions(new WorkspaceExtensionsForm(APP, false)).bindings().getFirst();
                assertEquals("trim", binding.id());
                assertEquals("无权核对部署目录", binding.diagnostic());
                database.jdbc.update("""
                        UPDATE t_sys_bill_conversion SET draft=(SELECT definition FROM t_sys_bill_conversion_release WHERE id=-9480309),
                            name='新转换名称' WHERE id=-9480308
                        """);
                var rule = new WorkspaceRelationForm(APP, "RULE", "-9480308");
                var changes = service.compare(new WorkspaceCompareForm(rule, null, null)).changes();
                assertEquals(1, changes.size());
                assertEquals("name", changes.getFirst().path());
                assertEquals("\"转换\"", changes.getFirst().before());
                assertEquals("\"新转换名称\"", changes.getFirst().after());
                permissions.when(() -> StpUtil.hasPermission(BillConversionPermission.CATALOG)).thenReturn(true);
                assertConversionBindings(service, conversions, rule);
                permissions.when(() -> StpUtil.hasPermission(WorkspacePermission.FORMULA_CATALOG)).thenReturn(true);
                assertFormulaBindings(service, rule);
                when(access.allowed("RULE", true)).thenReturn(false);
                assertEquals(1, service.compare(new WorkspaceCompareForm(reference, "1", "DRAFT")).relations().size());
                // 其他应用的转换以本应用单据为目标，审批与方案属于转换的源应用。
                database.jdbc.update("INSERT INTO t_sys_app(id,domain_id,number,name,icon) VALUES (-9480310,-9480300,'insight_orders','采购','app')");
                database.jdbc.update("""
                        UPDATE t_sys_bill_conversion SET source_key='verifyinsight.insight_orders.order',target_key='verifyinsight.trips.project' WHERE id=-9480308
                        """);
                database.jdbc.update("""
                        UPDATE t_sys_bill_conversion_release SET definition='{"rule":{"source":{"objectKey":"verifyinsight.insight_orders.order","version":1},
                        "target":{"objectKey":"verifyinsight.trips.project","version":1}}}' WHERE id=-9480309
                        """);
                var owners = Set.of(APP, "verifyinsight.insight_orders");
                var flows = mock(WorkspaceFlows.class);
                when(access.flows()).thenReturn(flows);
                when(access.allowed("RULE", true)).thenReturn(true);
                when(access.allowed("FLOW", true)).thenReturn(true);
                when(access.allowed("SOLUTION", true)).thenReturn(true);
                var approval = new WorkspaceFlows.Snapshot("105", "orderApproval", "订单审批", "verifyinsight.insight_orders.order", "1", 2,
                        List.of(new WorkspaceFlows.Node("push", "生成项目", "service", "verifyinsight.insight_orders.order:insightRule", "1")));
                when(flows.snapshots(owners, false, null, null)).thenReturn(List.of(approval));
                when(solutions.latest(owners)).thenReturn(Map.of(106L, json.readTree("""
                        {"application":"verifyinsight.insight_orders","number":"orderPack","name":"采购方案","release":"1.0.0",
                         "members":[{"kind":"FLOW","key":"orderApproval","version":2}]}
                        """)));
                var downstream = service.compare(new WorkspaceCompareForm(reference, null, null)).relations();
                assertEquals(List.of(APP + ".project", "insightRule", "orderApproval", "orderPack"), downstream.getLast().path());
                assertEquals("verifyinsight.insight_orders", downstream.getLast().resource().application());
                when(flows.snapshots(Set.of("verifyinsight.insight_orders"), false, "105", 2)).thenReturn(List.of(approval));
                var flow = downstream.stream().filter(item -> "FLOW".equals(item.resource().kind())).findFirst().orElseThrow();
                assertEquals("1", snapshots.load(flow.resource(), "2").body().path("businessRevision").asString());
                when(access.allowed("FLOW", true)).thenReturn(false);
                assertEquals(2, service.compare(new WorkspaceCompareForm(reference, null, null)).relations().size());
                when(access.allowed("DESIGN", true)).thenReturn(false);
                assertTrue(service.extensions(new WorkspaceExtensionsForm(APP, false)).bindings().isEmpty());
            });
        }
    }

    private void assertFormulaBindings(WorkspaceInsightService service, WorkspaceRelationForm rule) {
        // 没有绑定插件的宿主也能列出公式。只核对声明，不把固定值传给诊断页。
        database.jdbc.update("""
                UPDATE t_sys_bill_design SET draft='{"definition":{"rules":[{"id":"rate","enabled":true,"whenTrue":{
                "kind":"FUNCTION","key":"multiplyRound.v1","arguments":[{"fieldId":"amount"},{"kind":"LITERAL","literal":"0.8"},{"kind":"LITERAL","literal":"2"}]}}]}}'
                WHERE id=-9480305
                """);
        database.jdbc.update("""
                UPDATE t_sys_bill_conversion SET draft='{"rule":{"mappings":[{"value":{"kind":"FUNCTION","key":"gone.v1","arguments":[]}}]}}'
                WHERE id=-9480308
                """);
        var bindings = service.extensions(new WorkspaceExtensionsForm(APP, true)).bindings();
        assertEquals(2, bindings.size());
        assertEquals("rate", bindings.getFirst().id());
        assertNull(bindings.getFirst().diagnostic());
        assertEquals("LITERAL", bindings.getFirst().fields().get("单价（unitPrice）"));
        assertEquals("gone.v1", bindings.getLast().key());
        assertEquals("函数未登记、签名不符或依赖快照失效", bindings.getLast().diagnostic());
        assertEquals(bindings.getLast().diagnostic(), service.compare(new WorkspaceCompareForm(rule, null, null)).plugins().bindings().getFirst().diagnostic());
    }

    private void assertConversionBindings(WorkspaceInsightService service, BillConversionService conversions, WorkspaceRelationForm rule) {
        var parameters = Map.of("text", "TEXT");
        when(conversions.catalog()).thenReturn(List.of(
                new ConversionPluginVO("check.v1", "检查", "BEFORE", "JAVA", true, parameters, List.of()),
                new ConversionPluginVO("trim.v1", "清理", "AFTER", "JAVA", true, parameters, List.of("text"))));
        // 两端字段同名。源单允许读取，目标单未开放写入，不能复用源单判断或只核对参数名。
        database.jdbc.update("""
                UPDATE t_sys_bill_conversion SET draft='{
                  "rule":{"plugins":[
                    {"key":"check.v1","enabled":true,"bindings":{"text":"reason"}},
                    {"key":"trim.v1","enabled":true,"bindings":{"text":"reason"}}]},
                  "source":{"fields":[{"id":"reason","type":"TEXT","writable":true}]},
                  "target":{"fields":[{"id":"reason","type":"TEXT","writable":false}]}}'
                 WHERE id=-9480308
                """);
        var single = service.compare(new WorkspaceCompareForm(rule, null, null)).plugins().bindings();
        var all = service.extensions(new WorkspaceExtensionsForm(APP, true)).bindings();
        for (var bindings : List.of(single, all)) {
            assertEquals(2, bindings.size());
            assertNull(bindings.getFirst().diagnostic());
            assertEquals("绑定字段缺失、类型不符或目标不可写", bindings.getLast().diagnostic());
        }
    }
}
