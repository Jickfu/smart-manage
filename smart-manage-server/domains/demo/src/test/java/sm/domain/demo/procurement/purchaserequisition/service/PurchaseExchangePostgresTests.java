package sm.domain.demo.procurement.purchaserequisition.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillDraft.RowLink;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.billexchange.model.form.BillExchangeForm;
import sm.domain.sys.development.billexchange.model.vo.BillExchangeColumnsVO.Column;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.excel.ExcelWorkbookService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;

/** 将子行放在所属父行之前，实测工作簿中的行标识及其再次导入后的真实归属。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseExchangePostgresTests extends DemoSolutionFixture {
    private static final String ORDER = "demo.procurement.purchase_order";

    @Test
    void orderTemplateRoundTripsOutOfOrderChildren() throws Exception {
        var folder = Path.of("docs", "procurement");
        var supplier = Files.readString(folder.resolve("supplier.bill.json"));
        var material = Files.readString(folder.resolve("material.bill.json"));
        var order = Files.readString(folder.resolve("purchase_order.bill.json"));
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(supplier, false);
                publishDesign(material, false);
                publishDesign(order, true);
                var company = context.getBean(BillRuntimeService.class).save(new BillSaveForm("demo.procurement.supplier", 1, 1L, null, null, null,
                        Map.of("name", "金属零件厂", "shortName", "零件厂"), Map.of(), UUID.randomUUID(), "SUP001", null));
                var gateway = context.getBean(BillObjectGateway.class);
                var rows = Map.of("items", List.of(Map.<String, Object>of("quantity", "6", "materialName", "螺栓", "unit", "件"),
                        Map.<String, Object>of("quantity", "5", "materialName", "螺母", "unit", "件")),
                        "schedules", List.of(Map.<String, Object>of("quantity", "5", "deliveryDate", "2030-05-03"),
                                Map.<String, Object>of("quantity", "6", "deliveryDate", "2030-05-04")));
                var links = Map.of("items", List.of(new RowLink("bolt", null), new RowLink("nut", null)),
                        "schedules", List.of(new RowLink(null, "nut"), new RowLink(null, "bolt")));
                long source = gateway.createDraft(ORDER, 1, new BillDraft(1L, LocalDate.of(2030, 4, 1), Map.of("supplier", company, "currency", "CNY"), rows, links));
                var exchange = context.getBean(BillExchangeService.class);
                var options = """
                        {"objectKey":"demo.procurement.purchase_order","publishedVersion":1,"expectedOrgId":"1","layout":"IMPORT_TEMPLATE"}
                        """;
                var form = json.readValue(options, BillExchangeForm.class);
                var headers = exchange.columns(form).columns().stream().map(Column::title).toList();
                form.setIds(List.of(source));
                exchange.export(form);
                var workbook = ArgumentCaptor.forClass(byte[].class);
                verify(context.getBean(FileArtifactGateway.class)).create(any(), any(), any(), workbook.capture(), any(), any());
                var lines = context.getBean(ExcelWorkbookService.class).read(workbook.getValue(), headers);
                assertThat(lines).extracting(row -> row.values().get("物料明细.行标识")).containsExactly("1", "2");
                assertThat(lines).extracting(row -> row.values().get("交货计划.父行标识")).containsExactly("2", "1");
                var file = new MockMultipartFile("file", "采购订单.xlsx", BillExchangeService.XLSX, workbook.getValue());
                var request = UUID.randomUUID();
                assertThat(exchange.importFile(options, request, file, true).errors()).isEmpty();
                assertThat(exchange.importFile(options, request, file, false).total()).isOne();
                long copy = jdbc.queryForObject("SELECT id FROM t_demo_purchase_order WHERE id<>?", Long.class, source);
                var entries = gateway.read(ORDER, 1, copy).entries();
                assertThat(entries.get("schedules")).extracting(row -> row.parentRowId())
                        .containsExactly(entries.get("items").getLast().id(), entries.get("items").getFirst().id());
            });
        }
    }
}
