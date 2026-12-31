package sm.domain.sys.development.billexchange.service;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.form.BillExchangeReceiptForm;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 以正式权限登记、真实工作簿与发布后的物理表核验交换。文件存储由测试替身接收实际字节。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillExchangePostgresTests extends BillConversionFixture {
    private static final String BILL = """
            {"definition":{"objectKey":"sys.base.exbill","name":"物料申请","operations":["save"],"plugins":[],"listFields":["subject"],
              "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_sys_exbill","fields":[
                {"id":"subject","key":"subject","name":"主题","type":"TEXT","column":"subject","required":true},
                {"id":"total","key":"total","name":"合计","type":"INTEGER","column":"total","rules":{"sumFieldId":"quantity"}}]},
                {"id":"detail","key":"lines","name":"明细","tableName":"t_sys_exbill_line","fields":[
                {"id":"quantity","key":"amount","name":"数量","type":"INTEGER","column":"amount","required":true}]}],
              "layout":{"id":"root","type":"Flex","children":[
                {"id":"fields","type":"FieldPanel","children":[
                {"id":"subjectInput","type":"Field","fieldId":"subject"},{"id":"totalInput","type":"Field","fieldId":"total"}]},
                {"id":"table","type":"EntryTable","entityId":"detail","children":[
                {"id":"amountInput","type":"Field","fieldId":"quantity"}]}]}}}
            """;
    private static final String CATEGORY = """
            {"definition":{"objectKey":"sys.base.exgroup","name":"项目分类",
            "masterData":{"structure":"TREE","scope":"GLOBAL","lookupFields":[]},
            "entities":[{"id":"head","key":"head","name":"分类","tableName":"t_sys_exgroup","fields":[
             {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","required":true}]}],
            "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
             {"id":"nameInput","type":"Field","fieldId":"title"}]}]},
            "operations":["save","enable","disable"],"listFields":["title"],"plugins":[]}}
            """;
    private static final String PROJECT = """
            {"definition":{"objectKey":"sys.base.exproject","name":"项目",
            "masterData":{"structure":"GROUPED","scope":"ORGANIZATION","lookupFields":[],"groupFieldId":"category"},
            "entities":[{"id":"head","key":"head","name":"资料","tableName":"t_sys_exproject","fields":[
             {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","required":true},
             {"id":"category","key":"category","column":"category","name":"分类","type":"REFERENCE","required":true,
             "target":"BILL","objectRef":{"objectKey":"sys.base.exgroup","version":1,"properties":[]}}]}],
            "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
             {"id":"nameInput","type":"Field","fieldId":"title"},{"id":"groupInput","type":"Field","fieldId":"category"}]}]},
            "operations":["save","enable","disable"],"listFields":["title"],"plugins":[]}}
            """;

    @Override
    protected void registerProviders() {
        // 本组验证平台独立装配，无需业务领域处理器。
    }

    private BillExchangeForm form(String key) {
        var request = new BillExchangeForm();
        request.setObjectKey("sys.base." + key);
        request.setPublishedVersion(1);
        request.setExpectedOrgId(1L);
        request.setLayout(DataExportLayout.IMPORT_TEMPLATE);
        return request;
    }

    private MockMultipartFile file(List<String> headers, List<List<String>> rows) {
        var workbook = context.getBean(ExcelWorkbookService.class);
        return new MockMultipartFile("file", "data.xlsx", BillExchangeService.XLSX, workbook.write("数据", headers, rows));
    }

    private byte[] exported(BillExchangeService service, BillExchangeForm form) {
        service.export(form);
        var result = ArgumentCaptor.forClass(byte[].class);
        verify(context.getBean(FileArtifactGateway.class)).create(any(), any(), any(), result.capture(), any(), isNull());
        return result.getValue();
    }

    @Test
    void draftsKeepEntriesMappingsScopeTotalsAndReplayReceipt() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(BILL, false);
            var service = context.getBean(BillExchangeService.class);
            var form = form("exbill");
            assertThat(service.columns(form).columns()).extracting(column -> column.key())
                    .containsExactly("group", "bizDate", "head.subject", "lines.amount");
            form.setColumns(List.of(new BillExchangeForm.Column("group", "来源"), new BillExchangeForm.Column("head.subject", "摘要"),
                    new BillExchangeForm.Column("bizDate", "申请日期"), new BillExchangeForm.Column("lines.amount", "数量")));
            var headers = List.of("来源", "摘要", "申请日期", "数量");
            var workbook = context.getBean(ExcelWorkbookService.class);
            assertThat(workbook.read(service.template(form), headers)).isEmpty();
            var input = file(headers, List.of(List.of("A", "出差", "2030-02-03", "2"), List.of("B", "其他", "2030-02-04", "7"), List.of("A", "", "", "3")));
            var request = UUID.randomUUID();
            var options = json.writeValueAsString(form);
            assertThat(service.importFile(options, request, input, true).success()).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_exbill", Integer.class)).isZero();
            var receipt = service.importFile(options, request, input, false);
            assertThat(receipt.success()).isEqualTo(2);
            assertThat(service.importFile(options, request, input, false)).isEqualTo(receipt);
            assertThat(service.result(new BillExchangeReceiptForm(form.getObjectKey(), 1, 1L, request))).isEqualTo(receipt);
            assertThat(jdbc.queryForList("SELECT total FROM t_sys_exbill ORDER BY total", Integer.class)).containsExactly(5, 7);
            var id = jdbc.queryForObject("SELECT id FROM t_sys_exbill WHERE subject='出差'", Long.class);
            form.setIds(List.of(id));
            var rows = workbook.read(exported(service, form), headers);
            assertThat(rows).extracting(row -> row.values().get("数量")).containsExactly("2", "3");
            assertThat(rows).allMatch(row -> "出差".equals(row.values().get("摘要")));
            var changed = file(headers, List.of(List.of("A", "修改", "2030-02-03", "5")));
            assertThatThrownBy(() -> service.importFile(options, request, changed, false)).isInstanceOf(BizException.class).hasMessageContaining("同一批次");
        });
    }

    @Test
    void initializationResolvesParentAndReferenceNumbersAndNeverOverwrites() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(CATEGORY, false);
            publishDesign(PROJECT, false);
            var service = context.getBean(BillExchangeService.class);
            var category = form("exgroup");
            var input = file(List.of("编码", "上级编码", "名称"), List.of(List.of("EAST", "DELIVERY", "华东实施"), List.of("DELIVERY", "", "客户交付")));
            var request = UUID.randomUUID();
            var key = category.getObjectKey();
            assertThat(service.initialize(key, 1, 1, request, input, true).errors()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_exgroup", Integer.class)).isZero();
            assertThat(service.initialize(key, 1, 1, request, input, false).success()).isEqualTo(2);
            assertThat(service.initialize(key, 1, 1, UUID.randomUUID(), input, false).warnings()).anyMatch(message -> message.contains("2 条相同"));
            assertThat(service.importFile(json.writeValueAsString(category), UUID.randomUUID(), input, true).failed()).isEqualTo(2);
            var project = form("exproject");
            var headers = List.of("编码", "名称", "分类");
            var sample = file(headers, List.of(List.of("HZ", "杭州项目", "EAST")));
            var options = json.writeValueAsString(project);
            assertThat(service.importFile(options, UUID.randomUUID(), sample, false).success()).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    SELECT c.number FROM t_sys_exproject a JOIN t_sys_exgroup b ON a.category=b.id JOIN t_sys_exgroup c ON b.parent_id=c.id WHERE a.number='HZ'
                    """, String.class)).isEqualTo("DELIVERY");
            var workbook = context.getBean(ExcelWorkbookService.class);
            assertThat(workbook.read(exported(service, project), headers).getFirst().values().get("分类")).isEqualTo("EAST");
            var conflict = file(headers, List.of(List.of("HZ", "改名", "EAST")));
            assertThat(service.initialize(project.getObjectKey(), 1, 1, UUID.randomUUID(), conflict, true).errors()).anyMatch(message -> message.contains("不一致"));
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_exproject", String.class)).isEqualTo("杭州项目");
        });
    }

    @Test
    void columnSelectionRejectsReadOnlyTargetsAndMissingImportGrants() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(BILL, false);
            var service = context.getBean(BillExchangeService.class);
            var request = form("exbill");
            request.setColumns(List.of(new BillExchangeForm.Column("head.total", "总额")));
            assertThatThrownBy(() -> service.template(request)).hasMessageContaining("不可用");
            request.setColumns(null);
            when(user.isAdministrator()).thenReturn(false);
            var auth = context.getBean(UserAuthorizationAccessor.class);
            when(auth.permissionNumbers(1L, 1L)).thenReturn(List.of("sys:base:exbill:listPage", "sys:base:exbill:detail", "sys:base:exbill:save", "sys:base:exbill:export"));
            assertThat(service.columns(request).columns()).isNotEmpty();
            assertThatThrownBy(() -> service.template(request)).isInstanceOf(BizException.class).hasMessageContaining("无权");
            request.setPublishedVersion(2);
            assertThatThrownBy(() -> service.columns(request)).hasMessageContaining("版本");
        });
    }
}
