package sm.domain.demo.procurement.purchaserequisition.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.demo.procurement.purchaserequisition.constant.PurchaseRequisitionPermission;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionEntryForm;
import sm.domain.demo.procurement.purchaserequisition.model.form.PurchaseRequisitionSaveForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO.Status;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMoveForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.PushAllocationForm;
import sm.domain.sys.development.billconversion.model.form.PushAllocationForm.Share;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm;
import sm.domain.sys.development.billconversion.model.form.PushBatchForm.Part;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm.Quantity;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.billexchange.service.BillExchangeService;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mockStatic;

/** 同一组字段和同值分录走四条实际下推链。测试中的代码对象使用正式采购申请提供方。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class PurchaseRequisitionConversionPostgresTests extends PurchaseConversionFixture {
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

    @Test
    void copyKeepsPurchaseProviderExternalAndAllocatesAnIndependentPartialRule() {
        String application = "demo.procurement";
        String copy = "demo.receipt_lab";
        String target = application + ".purchasetarget";
        try (var login = mockStatic(StpUtil.class)) {
            login.when(() -> StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(MODEL.formatted("purchasetarget", "采购跟踪"), false);
                var rule = publishConversion(partialRule(CODE, target), null);
                var groups = context.getBean(WorkspaceGroupService.class);
                var group = groups.saveGroup(new WorkspaceGroupSaveForm(application, null, null, "receipt", "收货", null, 1));
                groups.move(new WorkspaceMoveForm(application, "RULE", String.valueOf(rule.id()), null, group.id()));
                var service = context.getBean(ApplicationReleaseService.class);
                var catalog = service.catalog(new ApplicationReleaseForm.Catalog(application, Mode.COPY));
                assertThat(catalog.items()).extracting(ApplicationReleaseVO.Resource::key).containsExactlyInAnyOrder(target, "purchaseReceipt");
                var members = catalog.items().stream().map(item -> {
                    var tables = new java.util.LinkedHashMap<String, String>();
                    item.tables().forEach((key, value) -> tables.put(key, value + "_copy"));
                    return new ApplicationReleaseForm.Choice(item.kind(), item.key(), Action.COPY,
                            item.kind() == Kind.RULE ? "copyReceipt" : copy + ".purchasetarget", tables);
                }).toList();
                var saved = service.save(new ApplicationReleaseForm(null, null, application, Mode.COPY, copy, "收货跟踪", members));
                var checked = service.check(new ApplicationReleaseForm.Check(saved.id(), saved.version()));
                assertThat(checked.issues()).isEmpty();
                var result = service.execute(new ApplicationReleaseForm.Execute(checked.id(), checked.version(), UUID.randomUUID().toString()));
                assertThat(result.issues()).isEmpty();
                assertThat(result.status()).isEqualTo(Status.SUCCESS);
                assertThat(jdbc.queryForObject("SELECT source_key FROM t_sys_bill_conversion WHERE number='copyReceipt'", String.class)).isEqualTo(CODE);
                assertThat(jdbc.queryForObject("SELECT target_key FROM t_sys_bill_conversion WHERE number='copyReceipt'", String.class)).isEqualTo(copy + ".purchasetarget");
                var copyId = jdbc.queryForObject("SELECT id::text FROM t_sys_bill_conversion WHERE number='copyReceipt'", String.class);
                assertThat(groups.groups(copy)).extracting(item -> item.number()).containsExactly("receipt");
                // 新规则可以在源单所属应用正常归组，不应被副本中的隐藏成员占用。
                groups.move(new WorkspaceMoveForm(application, "RULE", copyId, null, group.id()));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_purchasetarget_copy", Integer.class)).isZero();
            });
        }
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

    private static String partialRule(String source, String target) {
        return RULE.formatted(source, target).replace("\"plugins\":[]", "\"plugins\":[],\"allowRepeat\":true")
                .replace("\"mode\":\"EACH\"", "\"mode\":\"EACH\",\"sourceQuantityFieldId\":\"item_quantity\",\"targetQuantityFieldId\":\"item_quantity\"");
    }

    private static PushExecuteForm command(BillDocument source, long rule, int version, String request, Quantity... rows) {
        return new PushExecuteForm(CODE, source.header().id(), 1L, source.header().version(), source.header().bizDate(), rule, version, request, List.of(rows));
    }

    private static PurchaseRequisitionSaveForm adjust(BillDocument bill, String amount) {
        var form = new PurchaseRequisitionSaveForm();
        form.setId(bill.header().id());
        form.setVersion(bill.header().version());
        form.setSubject("数量调整");
        form.setBizDate(bill.header().bizDate());
        var rows = bill.entries().get("items");
        form.setEntries(rows.stream().map(item -> {
            var row = new PurchaseRequisitionEntryForm();
            row.setId(item.id());
            row.setMaterialName("螺丝");
            row.setUnit("件");
            row.setQuantity(new BigDecimal(amount));
            return row;
        }).toList());
        return form;
    }

    @Test
    void recalculatesBalancesByRuleAndLineAcrossVersionsAndReplaysTheOriginalSelection() {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var gateway = context.getBean(BillObjectGateway.class);
                var push = context.getBean(BillPushService.class);
                var service = context.getBean(PurchaseRequisitionTxService.class);
                var nested = new TransactionTemplate(database.transaction.getTransactionManager());
                nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
                var line = Map.<String, Object>of("materialName", "螺丝", "unit", "件", "quantity", "10.000000");
                var date = LocalDate.of(2030, 4, 2);
                long id = gateway.createDraft(CODE, 1, new BillDraft(1L, date, Map.of("subject", "同值行分批"), Map.of("items", List.of(line, line))));
                var source = gateway.read(CODE, 1, id);
                var request = new PushOptionsForm(CODE, id, 1L, source.header().version(), date);
                var rule = partialRule(CODE, CODE);
                var firstRule = publishConversion(rule, null);
                var otherRule = publishConversion(rule.replace("purchaseReceipt", "alternateReceipt"), null);
                long selected = source.entries().get("items").getLast().id();
                var four = new Quantity("purchaseItems", selected, "4.000000");
                var first = command(source, firstRule.id(), 1, UUID.randomUUID().toString(), four);
                long firstTarget = push.execute(first).id();
                var target = gateway.read(CODE, 1, firstTarget);
                assertThat(target.entries().get("items")).singleElement().satisfies(item -> assertThat(new BigDecimal((String) item.data().values().get("quantity"))).isEqualByComparingTo("4"));
                var upgraded = publishConversion(rule.replace("按申请生成明细", "按剩余量生成明细"), firstRule);
                var options = push.options(request);
                assertThat(options).hasSize(2);
                for (var option : options) {
                    var rows = option.quantityEntries().getFirst().rows();
                    assertThat(rows.getFirst().remaining()).isEqualTo("10");
                    assertThat(rows.getLast().remaining()).isEqualTo(option.ruleId() == otherRule.id() ? "10" : "6");
                    assertThat(rows.getLast().position()).isEqualTo(2);
                }
                var six = new Quantity("purchaseItems", selected, "6");
                var second = command(source, upgraded.id(), 2, UUID.randomUUID().toString(), six);
                long secondTarget = push.execute(second).id();
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> service.save(adjust(target, "5"))));
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> service.save(adjust(source, "9"))));
                service.save(adjust(target, "3"));
                service.save(adjust(gateway.read(CODE, 1, firstTarget), "3"));
                assertThat(push.options(request).stream().filter(item -> item.ruleId() == firstRule.id()).findFirst().orElseThrow()
                        .quantityEntries().getFirst().rows().getLast().remaining()).isEqualTo("1");
                assertThat(push.execute(first).id()).isEqualTo(firstTarget);
                assertThat(push.execute(command(source, firstRule.id(), 1, first.requestId(), new Quantity("purchaseItems", selected, "4"))).replayed()).isTrue();
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.execute(command(source, firstRule.id(), 1, first.requestId(), six))));
                var links = push.relations(new PushRelationsForm(CODE, id, 1L));
                var link = links.stream().filter(item -> item.id() == firstTarget).findFirst().orElseThrow().rows().getFirst();
                assertThat(link.sourceRowId()).isEqualTo(selected);
                assertThat(new BigDecimal(link.originalQuantity())).isEqualByComparingTo("4");
                assertThat(new BigDecimal(link.quantity())).isEqualByComparingTo("3");
                service.deleteById(secondTarget, gateway.read(CODE, 1, secondTarget).header().version());
                assertThat(push.options(request).stream().filter(item -> item.ruleId() == firstRule.id()).findFirst().orElseThrow()
                        .quantityEntries().getFirst().rows().getLast().remaining()).isEqualTo("7");
                assertThat(gateway.read(CODE, 1, id)).isEqualTo(source);
            });
        }
    }

    @Test
    void rejectsInvalidSelectionsAndAllowsExactFractionalTransfersToDesignedDocuments() {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var gateway = context.getBean(BillObjectGateway.class);
                var push = context.getBean(BillPushService.class);
                publishDesign(MODEL.formatted("purchasetarget", "采购跟踪"), false);
                String target = "demo.procurement.purchasetarget";
                var line = Map.<String, Object>of("materialName", "螺丝", "unit", "件", "quantity", "10.123456");
                var date = LocalDate.of(2030, 4, 2);
                long id = gateway.createDraft(CODE, 1, new BillDraft(1L, date, Map.of("subject", "按数量生成"), Map.of("items", List.of(line))));
                var source = gateway.read(CODE, 1, id);
                var published = publishConversion(partialRule(CODE, target), null);
                long rowId = source.entries().get("items").getFirst().id();
                var split = new Quantity("purchaseItems", rowId, "0.123456");
                var nested = new TransactionTemplate(database.transaction.getTransactionManager());
                nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
                for (var invalid : List.of(new Quantity[]{}, new Quantity[]{split, split}, new Quantity[]{new Quantity("other", rowId, "1")},
                        new Quantity[]{new Quantity("purchaseItems", rowId + 1, "1")}, new Quantity[]{new Quantity("purchaseItems", rowId, "0")},
                        new Quantity[]{new Quantity("purchaseItems", rowId, "0.0000001")}, new Quantity[]{new Quantity("purchaseItems", rowId, "10.123457")})) {
                    var command = command(source, published.id(), 1, UUID.randomUUID().toString(), invalid);
                    assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.execute(command)));
                }
                long pushed = push.execute(command(source, published.id(), 1, UUID.randomUUID().toString(), split)).id();
                var amount = gateway.read(target, 1, pushed).entries().get("items").getFirst().data().values().get("quantity");
                assertThat(new BigDecimal((String) amount)).isEqualByComparingTo("0.123456");
                var option = push.options(new PushOptionsForm(CODE, id, 1L, source.header().version(), date)).getFirst();
                assertThat(option.quantityEntries().getFirst().rows().getFirst().remaining()).isEqualTo("10");
            });
        }
    }

    @Test
    void twoOperatorsCannotBothPushSixOfTenWhileTheCodeProviderHoldsSharedLocks() throws Exception {
        try (var login = mockStatic(StpUtil.class)) {
            var gateway = context.getBean(BillObjectGateway.class);
            var push = context.getBean(BillPushService.class);
            var date = LocalDate.of(2030, 4, 2);
            String name = "race" + UUID.randomUUID().toString().replace("-", "");
            var command = database.transaction.execute(status -> {
                var rule = publishConversion(partialRule(CODE, CODE).replace("purchaseReceipt", name), null);
                var line = Map.<String, Object>of("materialName", "螺丝", "unit", "件", "quantity", "10");
                long id = gateway.createDraft(CODE, 1, new BillDraft(1L, date, Map.of("subject", name), Map.of("items", List.of(line))));
                var source = gateway.read(CODE, 1, id);
                var selected = new Quantity("purchaseItems", source.entries().get("items").getFirst().id(), "6");
                return command(source, rule.id(), 1, UUID.randomUUID().toString(), selected);
            });
            try {
                var second = new PushExecuteForm(CODE, command.id(), 1L, command.version(), date, command.ruleId(), 1,
                        UUID.randomUUID().toString(), command.quantities());
                var failure = assertThrows(ExecutionException.class, () -> database.verifyContention(() -> push.execute(command), () -> {
                    // 登录静态桩按线程持有，第二个事务仍以真实的业务提供方执行。
                    try (var other = mockStatic(StpUtil.class)) {
                        push.execute(second);
                    }
                }));
                assertThat(failure.getCause()).isInstanceOf(BizException.class).hasMessageContaining("剩余");
                var option = push.options(new PushOptionsForm(CODE, command.id(), 1L, command.version(), date)).getFirst();
                assertThat(option.quantityEntries().getFirst().rows().getFirst().remaining()).isEqualTo("4");
            } finally {
                // 并发测试必须实际提交。清理仅限本次唯一规则和对应单据。
                database.transaction.executeWithoutResult(status -> {
                    jdbc.update("DELETE FROM t_sys_bill_push_row WHERE push_id IN (SELECT id FROM t_sys_bill_push WHERE rule_id=?)", command.ruleId());
                    jdbc.update("DELETE FROM t_sys_bill_push WHERE rule_id=?", command.ruleId());
                    jdbc.update("DELETE FROM t_sys_bill_conversion_release WHERE rule_id=?", command.ruleId());
                    jdbc.update("DELETE FROM t_sys_bill_conversion WHERE id=?", command.ruleId());
                    jdbc.update("DELETE FROM t_demo_purchase_requisition_entry WHERE parent_id IN (SELECT id FROM t_demo_purchase_requisition WHERE subject=?)", name);
                    jdbc.update("DELETE FROM t_demo_purchase_requisition WHERE subject=?", name);
                });
            }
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

    @Test
    void splitsMergesReallocatesAppendsAndReleasesOnlyTheDeletedGroup() {
        try (var login = mockStatic(StpUtil.class)) {
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var nested = new TransactionTemplate(database.transaction.getTransactionManager());
                nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
                var gateway = context.getBean(BillObjectGateway.class);
                var push = context.getBean(BillPushService.class);
                publishDesign(MODEL.formatted("purchasegroup", "采购分组"), false);
                String target = "demo.procurement.purchasegroup";
                String config = """
                    "grouping":{"headFields":["head_subject"],"lineFields":["item_materialName","item_unit"],
                      "parameters":["head_subject"],"reductions":{},"append":true},
                    """;
                var rule = partialRule(CODE, target).replace("\"mappings\":[", config + "\"mappings\":[")
                        .replace("{\"target\":{\"scope\":\"head\",\"fieldId\":\"head_subject\"},\"onNull\":\"ERROR\",\"value\":{\"kind\":\"FIELD\",\"scope\":\"head\",\"fieldId\":\"head_subject\"}},", "");
                long published = publishConversion(rule, null).id();
                var date = LocalDate.of(2030, 4, 2);
                var line = Map.<String, Object>of("materialName", "螺丝", "unit", "件", "quantity", "10");
                var draft = new BillDraft(1L, date, Map.of("subject", "批次"), Map.of("items", List.of(line)));
                var first = gateway.read(CODE, 1, gateway.createDraft(CODE, 1, draft));
                var second = gateway.read(CODE, 1, gateway.createDraft(CODE, 1, draft));
                long source = first.header().id();
                var options = new PushOptionsForm(CODE, source, 1L, first.header().version(), date);
                var firstRow = first.entries().get("items").getFirst().id();
                var secondRow = second.entries().get("items").getFirst().id();
                var alpha = Map.of("head_subject", "一厂");
                var beta = Map.of("head_subject", "二厂");
                var parts = List.of(new Part(source, first.header().version(), firstRow, "4", alpha, null),
                        new Part(second.header().id(), second.header().version(), secondRow, "3", alpha, null),
                        new Part(source, first.header().version(), firstRow, "2", beta, null));
                String request = UUID.randomUUID().toString();
                var preview = push.batch(new PushBatchForm(CODE, 1, published, 1, date, request, null, null, parts, null));
                assertThat(preview.groups()).hasSize(2);
                assertThat(preview.groups().getFirst().allocations()).containsExactly(List.of(1, 2));
                var command = new PushBatchForm(CODE, 1, published, 1, date, request, null, null, parts, preview.confirmation());
                nested.executeWithoutResult(inner -> {
                    push.batch(command);
                    inner.setRollbackOnly();
                });
                assertThat(push.relations(new PushRelationsForm(CODE, source, 1L))).isEmpty();
                var changedIdentity = new PushBatchForm(CODE, 1, published, 1, date, UUID.randomUUID().toString(), null, null, parts, preview.confirmation());
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.batch(changedIdentity)));
                var receipts = push.batch(command).receipts();
                assertThat(receipts).hasSize(2);
                assertThat(push.batch(command).receipts()).allMatch(item -> item.replayed());
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.batch(new PushBatchForm(CODE, 1, published, 1, date, request, null, null, parts.reversed(), preview.confirmation()))));
                var id = receipts.getFirst().id();
                var merged = gateway.read(target, 1, id);
                var row = merged.entries().get("items").getFirst();
                assertThat(new BigDecimal(row.data().values().get("quantity").toString())).isEqualByComparingTo("7");
                var links = push.relations(new PushRelationsForm(target, id, 1L));
                assertThat(links).hasSize(2);
                var shares = links.stream().map(link -> new Share(link.relationId(), link.id() == source ? "5" : "2")).toList();
                var invalid = links.stream().map(link -> new Share(link.relationId(), "10")).toList();
                assertThrows(BizException.class, () -> nested.executeWithoutResult(inner -> push.reallocate(new PushAllocationForm(target, id, 1L, merged.header().version(), row.id(), invalid))));
                push.reallocate(new PushAllocationForm(target, id, 1L, merged.header().version(), row.id(), shares));
                assertThat(push.options(options).getFirst().quantityEntries().getFirst().rows().getFirst().remaining()).isEqualTo("3");
                var updated = gateway.read(target, 1, id);
                var extra = List.of(new Part(source, first.header().version(), firstRow, "3", alpha, row.id()));
                String append = UUID.randomUUID().toString();
                var confirm = push.batch(new PushBatchForm(CODE, 1, published, 1, date, append, id, updated.header().version(), extra, null));
                var previewRow = confirm.groups().getFirst().preview().entries().get("items").getFirst();
                assertThat(new BigDecimal(previewRow.values().get("quantity").toString())).isEqualByComparingTo("10");
                push.batch(new PushBatchForm(CODE, 1, published, 1, date, append, id, updated.header().version(), extra, confirm.confirmation()));
                var after = gateway.read(target, 1, id);
                assertThat(new BigDecimal(after.entries().get("items").getFirst().data().values().get("quantity").toString())).isEqualByComparingTo("10");
                context.getBean(BillRuntimeService.class).delete(new BillCommandForm(target, 1, id, after.header().version()));
                assertThat(push.options(options).getFirst().quantityEntries().getFirst().rows().getFirst().remaining()).isEqualTo("8");
                var replay = push.batch(command);
                assertThat(replay.unavailableCount()).isEqualTo(1);
                assertThat(replay.receipts()).singleElement().satisfies(visible -> {
                    assertThat(visible.replayed()).isTrue();
                    assertThat(visible.id()).isEqualTo(receipts.getLast().id());
                });
            });
        }
    }
}
