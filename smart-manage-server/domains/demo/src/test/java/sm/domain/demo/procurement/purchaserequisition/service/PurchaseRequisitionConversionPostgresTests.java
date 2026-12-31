package sm.domain.demo.procurement.purchaserequisition.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;

/** 同一组字段和同值分录走四条实际下推链。测试中的代码对象使用正式采购申请提供方。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseRequisitionConversionPostgresTests extends BillConversionFixture {
    private static final String CODE = PurchaseRequisitionResourceRegistration.RESOURCE_TYPE;
    private static final String MODEL = """
            {"definition":{"objectKey":"demo.procurement.%1$s","name":"%2$s","operations":["save","delete"],"plugins":[],"listFields":["head_subject"],
             "entities":[{"id":"header","key":"head","name":"基本信息","tableName":"t_demo_%1$s","fields":[
               {"id":"head_subject","key":"subject","name":"主题","type":"TEXT","column":"subject","required":true}]},
              {"id":"purchaseItems","key":"items","name":"采购明细","tableName":"t_demo_%1$s_entry","fields":[
               {"id":"item_materialName","key":"materialName","name":"物料名称","type":"TEXT","column":"material_name","required":true},
               {"id":"item_unit","key":"unit","name":"单位","type":"TEXT","column":"unit","required":true,"maxLength":32},
               {"id":"item_quantity","key":"quantity","name":"数量","type":"DECIMAL","column":"quantity","required":true,"precision":18,"scale":6}]}],
             "layout":{"id":"root","type":"Flex","children":[
               {"id":"panel","type":"FieldPanel","children":[{"id":"subjectInput","type":"Field","fieldId":"head_subject"}]},
               {"id":"table","type":"EntryTable","entityId":"purchaseItems","children":[
                {"id":"materialInput","type":"Field","fieldId":"item_materialName"},{"id":"unitInput","type":"Field","fieldId":"item_unit"},
                {"id":"quantityInput","type":"Field","fieldId":"item_quantity"}]}]}}}
            """;
    private static final String RULE = """
            {"number":"purchaseReceipt","name":"按申请生成明细","rule":{"schemaVersion":1,
             "source":{"objectKey":"%s","version":1},"target":{"objectKey":"%s","version":1},
             "bizDate":{"kind":"HEADER","key":"bizDate"},"plugins":[],
             "entries":[{"targetEntryId":"purchaseItems","sourceEntryId":"purchaseItems","mode":"EACH"}],
             "mappings":[
              {"target":{"scope":"head","fieldId":"head_subject"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"head","fieldId":"head_subject"}},
              {"target":{"scope":"purchaseItems","fieldId":"item_materialName"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"purchaseItems","fieldId":"item_materialName"}},
              {"target":{"scope":"purchaseItems","fieldId":"item_unit"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"purchaseItems","fieldId":"item_unit"}},
              {"target":{"scope":"purchaseItems","fieldId":"item_quantity"},"onNull":"ERROR","value":{"kind":"FIELD","scope":"purchaseItems","fieldId":"item_quantity"}}]}}
            """;

    @BeforeAll
    static void migrate() {
        PurchaseRequisitionWritePostgresTests.migratePurchaseDomain();
    }

    @Override
    protected void registerProviders() {
        session.getConfiguration().addMapper(PurchaseRequisitionMapper.class);
        session.getConfiguration().addMapper(PurchaseRequisitionEntryMapper.class);
        context.registerBean(PurchaseRequisitionMapper.class, () -> session.getMapper(PurchaseRequisitionMapper.class));
        context.registerBean(PurchaseRequisitionEntryMapper.class, () -> session.getMapper(PurchaseRequisitionEntryMapper.class));
        context.registerBean(PurchaseRequisitionDataScope.class, () -> new PurchaseRequisitionDataScope((resource, action) -> dataScope(1L, 1L, resource, action)));
        context.register(LocalValidatorFactoryBean.class, PurchaseRequisitionNumberReferenceProvider.class, PurchaseRequisitionWriter.class, PurchaseRequisitionTxService.class,
                PurchaseRequisitionResourceRegistration.class, PurchaseRequisitionBillProvider.class);
    }

    @Test
    void importReassemblesRepeatedHeaderAndKeepsEqualEntriesSeparate() {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var exchange = context.getBean(BillExchangeService.class);
                var options = """
                        {"objectKey":"demo.procurement.purchase-requisition","publishedVersion":1,"expectedOrgId":"1","layout":"IMPORT_TEMPLATE"}
                        """;
                var header = List.of("分组标识", "业务日期", "主题", "需求日期", "申请原因", "采购明细.物料名称", "采购明细.规格型号", "采购明细.单位", "采购明细.数量", "采购明细.需求日期", "采购明细.备注");
                var row = List.of("A01", "2030-04-01", "采购批量新增", "", "", "螺丝", "", "件", "2.125000", "", "");
                var content = context.getBean(ExcelWorkbookService.class).write("数据", header, List.of(row, row));
                var file = new MockMultipartFile("file", "采购申请.xlsx", BillExchangeService.XLSX, content);
                var request = UUID.randomUUID();
                assertThat(exchange.importFile(options, request, file, true).errors()).isEmpty();
                var result = exchange.importFile(options, request, file, false);
                assertThat(result.total()).isOne();
                assertThat(exchange.importFile(options, request, file, false)).isEqualTo(result);
                var id = jdbc.queryForObject("SELECT id FROM t_demo_purchase_requisition WHERE subject='采购批量新增' AND org_id=1 AND applicant_id=1 AND bill_status='A'", Long.class);
                var document = context.getBean(BillObjectGateway.class).read(CODE, 1, id);
                assertThat(document.entries().get("items")).hasSize(2);
                login.verify(() -> StpUtil.checkPermission(PurchaseRequisitionPermission.IMPORT), org.mockito.Mockito.atLeastOnce());
            });
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void publishSimulatePushReplayAndLinkEqualRows(boolean codeSource, boolean codeTarget) {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var gateway = context.getBean(BillObjectGateway.class);
                if (!codeSource) {
                    publishDesign(MODEL.formatted("purchasesource", "物料需求"), false);
                }
                if (!codeTarget) {
                    publishDesign(MODEL.formatted("purchasetarget", "采购跟踪"), false);
                }
                String source = codeSource ? CODE : "demo.procurement.purchasesource";
                String target = codeTarget ? CODE : "demo.procurement.purchasetarget";
                var date = LocalDate.of(2030, 4, 2);
                var line = Map.<String, Object>of("materialName", "螺丝", "unit", "件", "quantity", "2.125000");
                long id = gateway.createDraft(source, 1, new BillDraft(1L, date, Map.of("subject", "同值明细"), Map.of("items", List.of(line, line))));
                var input = gateway.read(source, 1, id);
                String document = RULE.formatted(source, target);
                var published = publishConversion(document, null);
                var rule = json.readValue(document, ConversionSaveForm.class);
                var preview = context.getBean(BillConversionService.class)
                        .simulate(new ConversionSimulationForm(rule.rule(), List.of(), id, input.header().version(), 1L, date));
                assertThat(preview.issues()).isEmpty();
                assertThat(preview.status()).isEqualTo("PASSED");
                if (codeSource != codeTarget) {
                    var delivery = context.getBean(ConversionDelivery.class);
                    var exported = delivery.find(rule.number());
                    assertThat(delivery.published()).contains(exported.item());
                    assertThat(exported.externalCodes()).containsOnlyKeys(CODE);
                    String design = codeSource ? target : source;
                    var plan = delivery.plan(exported, Map.of(design, gateway.lockDefinition(design, 1)));
                    assertThat(plan.changed()).isFalse();
                    delivery.install(exported, plan);
                }
                var push = context.getBean(BillPushService.class);
                var request = new PushExecuteForm(source, id, 1L, input.header().version(), date, published.id(), 1, UUID.randomUUID().toString());
                var receipt = push.execute(request);
                assertThat(receipt.objectKey()).isEqualTo(target);
                assertThat(push.execute(request).id()).isEqualTo(receipt.id());
                var result = gateway.read(target, 1, receipt.id());
                var lines = result.entries().get("items");
                assertThat(lines).hasSize(2);
                assertThat(lines.getFirst().data().values()).isEqualTo(lines.getLast().data().values());
                var links = push.relations(new PushRelationsForm(source, id, 1L)).getFirst().rows();
                assertThat(links).hasSize(2);
                for (int index = 0; index < lines.size(); index++) {
                    long sourceId = input.entries().get("items").get(index).id();
                    long targetId = lines.get(index).id();
                    assertThat(links).anyMatch(link -> link.sourceRowId() == sourceId && link.targetRowId() == targetId);
                }
                if (codeSource) {
                    requireSourceProtection(input);
                }
            });
        }
    }

    private void requireSourceProtection(BillDocument source) {
        var change = new PurchaseRequisitionSaveForm();
        change.setId(source.header().id());
        change.setVersion(source.header().version());
        change.setSubject("尝试删除已引用的行");
        change.setBizDate(source.header().bizDate());
        var rows = source.entries().get("items");
        var row = new PurchaseRequisitionEntryForm();
        row.setId(rows.getFirst().id());
        row.setMaterialName("螺丝");
        row.setUnit("件");
        row.setQuantity(java.math.BigDecimal.ONE);
        change.setEntries(List.of(row));
        change.setRemovedEntryIds(List.of(rows.getLast().id()));
        var service = context.getBean(PurchaseRequisitionTxService.class);
        assertThat(assertThrows(BizException.class, () -> service.save(change)).getMsg()).contains("不能移除对应的源行");
    }
}
