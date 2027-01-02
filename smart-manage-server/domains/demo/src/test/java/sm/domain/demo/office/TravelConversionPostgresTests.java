package sm.domain.demo.office;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceGroupSaveForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspacePageForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceRelationForm;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceGroupService;
import sm.domain.sys.development.appworkspace.service.WorkspaceResourceService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.Outcome;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowSubmission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 直接读办公样板的两个设计包和规则。只替换可选工作流的提交边界，后台按同一业务契约回调。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelConversionPostgresTests extends TravelSolutionFixture {
    private static final long ROUND = 98001L;

    @Test
    void travelWorkspaceUsesSavedDesignsAndRealMembershipsWithoutChangingDelivery() throws Exception {
        var examples = Path.of("docs", "office");
        var travel = json.treeToValue(json.readTree(Files.readString(examples.resolve("travel.bill.json"))).required("definition"), BillDefinitionForm.class);
        String expense = Files.readString(examples.resolve("expense.bill.json"));
        String rule = Files.readString(examples.resolve("travel-expense.conversion.json"));
        var workspace = context.getBean(WorkspaceResourceService.class);
        var designs = context.getBean(BillDesignService.class);
        var solutions = context.getBean(AppSolutionService.class);
        var groups = context.getBean(WorkspaceGroupService.class);
        var query = new WorkspacePageForm();
        query.setApplication("demo.office");
        query.setKind("BILL");
        try (var permissions = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                var group = groups.saveGroup(new WorkspaceGroupSaveForm("demo.office", null, null, "trip", "差旅", null, 1));
                var saved = designs.save(new BillDesignForm(null, null, travel, group.id()));
                query.setGroupId(group.id());
                var draft = workspace.listPage(query).getRecords().getFirst();
                assertThat(draft.status()).isEqualTo("DRAFT");
                assertThat(draft.number()).isEqualTo(SOURCE);
                assertThat(draft.groupId()).isEqualTo(group.id());
                assertThat(draft.publishedVersion()).isNull();
                designs.publish(new BillDesignForm(SOURCE, saved.version(), null));
                publishDesign(expense, false);
                publishConversion(rule, null);
                var solution = solutions.save(new SolutionSaveForm(null, null, "travel_expense", "差旅管理", "demo.office", List.of(SOURCE, TARGET), List.of("createExpense"), List.of(), group.id()));
                assertThat(workspace.listPage(query).getRecords()).singleElement().satisfies(item -> {
                    assertThat(item.status()).isEqualTo("PUBLISHED");
                    assertThat(item.publishedVersion()).isEqualTo("1");
                });
                query.setGroupId(null);
                query.setUngrouped(true);
                assertThat(workspace.listPage(query).getRecords()).extracting(WorkspaceResourceVO::number).containsExactly(TARGET);
                query.setUngrouped(false);
                query.setKeyword(" TRAVEL ");
                assertThat(workspace.listPage(query).getTotal()).isOne();
                query.setKeyword("%");
                assertThat(workspace.listPage(query).getTotal()).isZero();
                var direct = workspace.relations(new WorkspaceRelationForm("demo.office", "BILL", draft.resourceId()));
                assertThat(direct).extracting(WorkspaceResourceVO::number).containsExactlyInAnyOrder("createExpense", "travel_expense");
                var ruleId = direct.stream().filter(item -> "RULE".equals(item.kind())).findFirst().orElseThrow().resourceId();
                assertThat(workspace.relations(new WorkspaceRelationForm("demo.office", "RULE", ruleId))).extracting(WorkspaceResourceVO::number)
                        .containsExactlyInAnyOrder(SOURCE, TARGET, "travel_expense");
                var members = new WorkspaceRelationForm("demo.office", "SOLUTION", solution.id().toString());
                assertThat(workspace.relations(members)).extracting(WorkspaceResourceVO::number).containsExactlyInAnyOrder(SOURCE, TARGET, "createExpense");
                var filter = new SolutionPageForm();
                filter.setApplication("other.office");
                assertThat(solutions.listPage(filter).getTotal()).isZero();
                assertThat(solutions.listPage(filter).getRecords()).isEmpty();
                filter.setApplication("demo.office");
                assertThat(solutions.listPage(filter).getTotal()).isOne();
                assertThat(solutions.listPage(filter).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(solution.id()));
                var current = designs.detail(new BillDesignForm(SOURCE, null, null));
                var edited = (tools.jackson.databind.node.ObjectNode) json.valueToTree(current.definition());
                edited.put("name", "出差申请（草稿）");
                designs.save(new BillDesignForm(SOURCE, current.version(), json.treeToValue(edited, BillDefinitionForm.class)));
                query.setKeyword(SOURCE);
                assertThat(workspace.listPage(query).getRecords()).singleElement().satisfies(item -> {
                    assertThat(item.status()).isEqualTo("CHANGED");
                    assertThat(item.publishedVersion()).isEqualTo("1");
                });
                assertThat(direct).filteredOn(item -> "RULE".equals(item.kind())).singleElement().satisfies(item -> {
                    assertThat(item.sourceVersion()).isOne();
                    assertThat(item.targetVersion()).isOne();
                });
                permissions.when(() -> StpUtil.hasPermission(sm.domain.sys.development.billconversion.constant.BillConversionPermission.DETAIL)).thenReturn(false);
                assertThat(workspace.relations(members)).extracting(WorkspaceResourceVO::number).containsExactlyInAnyOrder(SOURCE, TARGET);
            });
        }
    }

    @Test
    void travelUsesAuthorizedItemNumberAndChecksOnlyTheOverLimitRowAtSubmit() throws Exception {
        var samples = Path.of("docs", "office");
        var design = (tools.jackson.databind.node.ObjectNode) json.readTree(Files.readString(samples.resolve("travel.bill.json")));
        var definition = (tools.jackson.databind.node.ObjectNode) design.required("definition");
        definition.putArray("rules").add(json.readTree(Files.readString(samples.resolve("hotel-reason.rule.json"))));
        String withRule = design.put("schemaVersion", 6).toString();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(withRule, false);
            var day = LocalDate.of(2030, 5, 1);
            var head = travelDraft(day, Map.of()).values();
            var hotel = "541100000000000022";
            Map<String, Object> equal = Map.of("item", "第一晚", "costItem", hotel, "amount", "500.00", "notes", "");
            Map<String, Object> high = Map.of("item", "第二晚", "costItem", hotel, "amount", "500.01", "notes", "");
            var draft = new BillDraft(1L, day, head, Map.of("costs", List.of(equal, high)));
            var gateway = context.getBean(BillObjectGateway.class);
            assertThat(gateway.prepareDraft(SOURCE, 1, draft).head().values()).containsEntry("estimatedAmount", "1000.01");
            var failure = assertThrows(BizException.class, () -> submit(SOURCE, draft));
            assertThat(failure.getMsg()).contains("预计费用第2行", "超标住宿说明");
            var corrected = new java.util.LinkedHashMap<>(high);
            corrected.put("notes", "展会期间协议酒店无房");
            long id = submit(SOURCE, new BillDraft(1L, day, head, Map.of("costs", List.of(corrected, equal))));
            assertThat(gateway.read(SOURCE, 1, id).entries().get("costs")).hasSize(2);
        });
    }

    @Test
    void workspaceChecksLegacyDefinitionAndOnlyListsCompleteReferences() throws Exception {
        var samples = Path.of("docs", "office");
        // 首版裸定义不含业务设置。使用相同结构验证旧单据不被扩权或自动更换编号。
        var legacy = (tools.jackson.databind.node.ObjectNode) json.readTree(Files.readString(samples.resolve("travel.bill.json")));
        ((tools.jackson.databind.node.ObjectNode) legacy.path("definition")).remove(List.of("numbering", "attachments", "dataPolicy", "sourceLockedFields"));
        String travel = legacy.put("schemaVersion", 2).toString();
        String expense = Files.readString(samples.resolve("expense.bill.json"));
        var workspace = context.getBean(WorkspaceResourceService.class);
        var query = new WorkspacePageForm();
        query.setApplication("demo.office");
        query.setKind("BILL");
        query.setKeyword(SOURCE);
        try (var permissions = org.mockito.Mockito.mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(org.mockito.ArgumentMatchers.anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                publishDesign(travel, false);
                publishDesign(expense, false);
                // 模拟首次保存升级了草稿格式，而不可变发布版仍为首版裸定义。
                jdbc.update("""
                    UPDATE t_sys_bill_release SET definition=(definition::jsonb->'definition')::text
                    WHERE design_id=(SELECT id FROM t_sys_bill_design WHERE object_key=?)
                    """, SOURCE);
                var row = workspace.listPage(query).getRecords().getFirst();
                assertThat(row.status()).isEqualTo("PUBLISHED");
                var source = new WorkspaceRelationForm("demo.office", "BILL", row.resourceId());
                var oldDraft = (tools.jackson.databind.node.ObjectNode) json.readTree(travel).required("definition");
                var field = (tools.jackson.databind.node.ObjectNode) oldDraft.at("/entities/1/fields/0");
                var ref = field.putObject("objectRef").put("objectKey", "expense").put("version", 1);
                jdbc.update("UPDATE t_sys_bill_design SET draft=? WHERE object_key=?", json.writeValueAsString(oldDraft), SOURCE);
                assertThat(workspace.relations(source)).isEmpty();
                ref.put("objectKey", TARGET).put("version", 0);
                jdbc.update("UPDATE t_sys_bill_design SET draft=? WHERE object_key=?", json.writeValueAsString(oldDraft), SOURCE);
                assertThat(workspace.relations(source)).isEmpty();
                ref.put("version", 1);
                jdbc.update("UPDATE t_sys_bill_design SET draft=? WHERE object_key=?", json.writeValueAsString(oldDraft), SOURCE);
                var target = workspace.relations(source).getFirst();
                assertThat(target.number()).isEqualTo(TARGET);
                assertThat(target.relation()).contains("V1");
                assertThat(workspace.relations(new WorkspaceRelationForm("demo.office", "BILL", target.resourceId())))
                        .extracting(WorkspaceResourceVO::number).containsExactly(SOURCE);
            });
        }
    }

    private record Delivery(String first, String upgrade) {
    }

    /** 从真实样板生成制品，回滚来源事务。接收方只能通过压缩包看到方案，不能访问来源设计行或发布记录。 */
    private Delivery sourcePackages() throws Exception {
        var examples = Path.of("docs", "office");
        String travel = Files.readString(examples.resolve("travel.bill.json"));
        String expense = Files.readString(examples.resolve("expense.bill.json"));
        String rule = Files.readString(examples.resolve("travel-expense.conversion.json"));
        var service = context.getBean(AppSolutionService.class);
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(travel, false);
            publishDesign(expense, false);
            publishConversion(rule, null);
            var saved = service.save(new SolutionSaveForm(null, null, "travel_expense", "差旅管理", "demo.office", List.of(SOURCE, TARGET), List.of("createExpense"), List.of()));
            var first = service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "首次交付", Map.of(SOURCE, 1, TARGET, 1, "createExpense", 1)));
            var download = service.download(new SolutionDownloadForm(saved.id(), "1.0.0"));
            assertThat(download.filename()).isEqualTo("travel_expense-1.0.0.zip");
            var keyword = new SolutionPageForm();
            keyword.setKeyword(" TRAVEL_ ");
            assertThat(service.listPage(keyword).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(saved.id()));
            keyword.setKeyword("%");
            assertThat(service.listPage(keyword).getRecords()).isEmpty();
            assertThat(first.releases()).hasSize(1);
            var designs = context.getBean(BillDesignService.class);
            var before = designs.detail(new BillDesignForm(SOURCE, null, null));
            var model = json.valueToTree(before.definition());
            var fields = (tools.jackson.databind.node.ArrayNode) model.path("entities").get(0).path("fields");
            fields.addObject().put("id", "travelHead_note").put("key", "note").put("name", "出行说明")
                    .put("type", "TEXT").put("column", "trip_note").put("maxLength", 128).put("required", false);
            var panel = (tools.jackson.databind.node.ArrayNode) model.at("/layout/children/0/children/0/children");
            panel.addObject().put("type", "Field").put("id", "editor_travelHead_note").put("fieldId", "travelHead_note");
            var release = publishTravelBatch(new BillDesignForm(SOURCE, before.version(), json.treeToValue(model, BillDefinitionForm.class)));
            assertThat(release.steps()).filteredOn(item -> SOURCE.equals(item.key())).singleElement().satisfies(item -> {
                assertThat(item.version()).isEqualTo(2);
                assertThat(item.evolution().steps()).isNotEmpty();
            });
            var second = service.publish(new SolutionPublishForm(saved.id(), first.version(), "1.1.0", "新增出行说明", Map.of(SOURCE, 2, TARGET, 1, "createExpense", 2)));
            assertThat(second.releases()).hasSize(2);
            assertThat(service.download(new SolutionDownloadForm(saved.id(), "1.0.0")).content()).isEqualTo(download.content());
            var upgrade = service.download(new SolutionDownloadForm(saved.id(), "1.1.0"));
            return new Delivery(Base64.getEncoder().encodeToString(download.content()), Base64.getEncoder().encodeToString(upgrade.content()));
        });
    }

    private SolutionInstallForm installRequest(String content) {
        var view = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        assertThat(view.issues()).isEmpty();
        assertThat(view.items()).hasSize(3);
        return new SolutionInstallForm(content, view.planId(), UUID.randomUUID().toString());
    }

    @Test
    void applicationSolutionPublishesInstallsPushesAndUpgradesWithoutChangingLocalData() throws Exception {
        var packages = sourcePackages();
        var service = context.getBean(AppSolutionService.class);
        var installer = context.getBean(SolutionInstallService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var install = installRequest(packages.first());
            assertThat(jdbc.queryForObject("select to_regclass('public.t_demo_travel') is null", Boolean.class)).isTrue();
            assertThat(service.installedPage(new SolutionPageForm()).getRecords()).isEmpty();
            var result = installer.install(install);
            assertThat(result.status()).as(result.message()).isEqualTo("SUCCESS");
            assertThat(installer.install(install)).isEqualTo(result);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_menu WHERE component IN ('demo/office/travel', 'demo/office/expense')", Integer.class)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_permission WHERE number LIKE 'demo:office:travel:%' OR number LIKE 'demo:office:expense:%'", Integer.class)).isEqualTo(16);
            assertThat(jdbc.queryForList("SELECT number FROM t_sys_permission WHERE number IN ('demo:office:travel:print','demo:office:expense:print')", String.class))
                    .containsExactlyInAnyOrder("demo:office:travel:print", "demo:office:expense:print");
            assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM pg_tables WHERE schemaname='public'
                AND tablename IN ('t_demo_travel','t_demo_travel_cost','t_demo_travel_refs','t_demo_expense','t_demo_expense_cost')
                """, Integer.class)).isEqualTo(5);
            assertThat(installer.install(installRequest(packages.first())).status()).isEqualTo("UNCHANGED");
            var day = LocalDate.of(2030, 5, 1);
            long travelId = submitTravel(day);
            var gateway = context.getBean(BillObjectGateway.class);
            var travel = gateway.read(SOURCE, 1, travelId);
            long rule = jdbc.queryForObject("SELECT id FROM t_sys_bill_conversion WHERE number='createExpense'", Long.class);
            var receipt = context.getBean(BillPushService.class).execute(new PushExecuteForm(SOURCE, travelId, 1L, travel.header().version(), day, rule, 1, UUID.randomUUID().toString()));
            jdbc.update("UPDATE t_sys_menu SET name='本地出差' WHERE component='demo/office/travel'");
            var upgraded = installer.install(installRequest(packages.upgrade()));
            assertThat(upgraded.status()).as(upgraded.message()).isEqualTo("SUCCESS");
            assertThat(upgraded.items()).filteredOn(item -> SOURCE.equals(item.key())).singleElement().satisfies(item -> {
                assertThat(item.sourceDigest()).matches("[a-f0-9]{64}");
                assertThat(item.changes()).anyMatch(change -> change.contains("V1 → V2"));
                assertThat(item.evolution().steps()).isNotEmpty();
            });
            assertThat(upgraded.items()).extracting(SolutionStepVO::action).containsExactlyInAnyOrder("KEEP", "UPDATE", "UPDATE");
            assertThat(jdbc.queryForObject("SELECT name FROM t_sys_menu WHERE component='demo/office/travel'", String.class)).isEqualTo("本地出差");
            assertThat(jdbc.queryForObject("SELECT trip_note FROM t_demo_travel WHERE id=?", String.class, travelId)).isNull();
            assertThat(gateway.read(TARGET, 1, receipt.id()).head().values()).containsEntry("estimatedAmount", "123.45").containsEntry("sourceNumber", travel.header().number());
            assertThat(service.plan(new SolutionPlanForm(packages.first())).issues()).anyMatch(issue -> issue.contains("降级"));
            assertThat(service.historyPage(new SolutionPageForm()).getRecords()).hasSize(3);
            assertThat(service.installedPage(new SolutionPageForm()).getRecords().getFirst().release()).isEqualTo("1.1.0");
            jdbc.execute("ALTER TABLE t_demo_travel ADD COLUMN unmanaged int");
            assertThat(service.plan(new SolutionPlanForm(packages.upgrade())).issues()).anyMatch(issue -> issue.contains("实际列"));
        });
    }

    @Test
    void occupiedTableAfterPreviewCannotBeAdoptedOrLeaveAPartialInstallation() throws Exception {
        var packages = sourcePackages();
        var service = context.getBean(AppSolutionService.class);
        var installer = context.getBean(SolutionInstallService.class);
        var request = installRequest(packages.first());
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            jdbc.execute("CREATE TABLE public.t_demo_travel (local_data text)");
            jdbc.update("INSERT INTO public.t_demo_travel VALUES ('本地记录')");
            var failed = installer.install(request);
            assertThat(failed.status()).isEqualTo("FAILED");
            assertThat(installer.install(request)).isEqualTo(failed);
            assertThat(jdbc.queryForObject("SELECT local_data FROM public.t_demo_travel", String.class)).isEqualTo("本地记录");
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.t_demo_expense') IS NULL", Boolean.class)).isTrue();
            assertThat(service.installedPage(new SolutionPageForm()).getRecords()).isEmpty();
        });
    }

    @Test
    void publishingRequiresConfirmedMemberRevisions() throws Exception {
        var travel = Files.readString(Path.of("docs", "office", "travel.bill.json"));
        var service = context.getBean(AppSolutionService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(travel, false);
            var saved = service.save(new SolutionSaveForm(null, null, "travel_only", "出差", "demo.office", List.of(SOURCE), List.of(), List.of()));
            var stale = new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "出差", Map.of(SOURCE, 2));
            assertThat(assertThrows(BizException.class, () -> service.publish(stale)).getMsg()).contains("成员版本已变化");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app_solution_release WHERE solution_id=?", Integer.class, saved.id())).isZero();
        });
    }

    @Test
    void failedInstallationRollsBackSchemaCatalogAndRulesWhileRetainingOneReceipt() throws Exception {
        var packages = sourcePackages();
        var installer = context.getBean(SolutionInstallService.class);
        var request = installRequest(packages.first());
        // 仅在一次性验证库向最后的安装指针插入注入失败，确保此前已执行的 DDL 和两类发布全部回滚。
        jdbc.execute("ALTER TABLE t_sys_app_solution_install ADD CONSTRAINT test_reject_travel_install CHECK(number <> 'travel_expense')");
        try {
            var failed = installer.install(request);
            assertThat(failed.status()).isEqualTo("FAILED");
            assertThat(installer.install(request)).isEqualTo(failed);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app_solution_run WHERE request_id=?", Integer.class, request.requestId())).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.t_demo_travel') IS NULL AND to_regclass('public.t_demo_expense') IS NULL", Boolean.class)).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_feature WHERE feature_key IN ('demo/office/travel','demo/office/expense')", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_conversion WHERE number='createExpense'", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app_solution_member WHERE resource_key=?", Integer.class, SOURCE)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE t_sys_app_solution_install DROP CONSTRAINT test_reject_travel_install");
            jdbc.update("DELETE FROM t_sys_app_solution_run WHERE request_id=? AND status='FAILED'", request.requestId());
        }
    }

    @Test
    void cleanTargetRebindsHigherSourceRevisionsAndKeepsLocalDrafts() throws Exception {
        var packages = sourcePackages();
        var service = context.getBean(AppSolutionService.class);
        var installer = context.getBean(SolutionInstallService.class);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var installed = installer.install(installRequest(packages.upgrade()));
            assertThat(installed.status()).as(installed.message()).isEqualTo("SUCCESS");
            assertThat(installed.items()).extracting(SolutionStepVO::version).containsOnly(1);
            assertThat(installed.items()).extracting(SolutionStepVO::sourceVersion).containsExactlyInAnyOrder(2, 1, 2);
            assertThat(jdbc.queryForObject("SELECT source_version FROM t_sys_bill_conversion WHERE number='createExpense'", Integer.class)).isEqualTo(1);
            var designs = context.getBean(BillDesignService.class);
            var before = designs.detail(new BillDesignForm(SOURCE, null, null));
            var model = json.valueToTree(before.definition());
            ((tools.jackson.databind.node.ObjectNode) model).put("name", "本地待确认");
            var draft = designs.save(new BillDesignForm(SOURCE, before.version(), json.treeToValue(model, BillDefinitionForm.class)));
            var conflict = assertThrows(BizException.class, () -> designs.publish(new BillDesignForm(SOURCE, draft.version(), null)));
            assertThat(conflict.getMsg()).contains("通过方案升级发布");
            assertThat(service.plan(new SolutionPlanForm(packages.upgrade())).issues()).anyMatch(issue -> issue.contains("草稿"));
            assertThat(designs.detail(new BillDesignForm(SOURCE, null, null)).name()).isEqualTo("本地待确认");
        });
    }

    @Test
    void automaticNodeUsesOnlyTheRemainderAndReplaysBeforeCheckingExhaustion() throws Exception {
        var examples = Path.of("docs", "office");
        String travel = Files.readString(examples.resolve("travel.bill.json"));
        String expense = Files.readString(examples.resolve("expense.bill.json"));
        // 本例单独配置逐行的金额额度，不改变标准差旅样板中实际费用留待本人填写的约定。
        String rule = Files.readString(examples.resolve("travel-expense.conversion.json"))
                .replace("\"allowRepeat\": false", "\"allowRepeat\": true")
                .replace("\"mode\": \"EMPTY\"", """
                        "mode":"EACH","sourceEntryId":"travelCosts","sourceQuantityFieldId":"travelCosts_amount","targetQuantityFieldId":"expenseCosts_amount"
                        """).replace("\"mappings\": [", """
                        "mappings": [
                        {"target":{"scope":"expenseCosts","fieldId":"expenseCosts_item"},"value":{"kind":"FIELD","scope":"travelCosts","fieldId":"travelCosts_item"},"onNull":"ERROR"},
                        {"target":{"scope":"expenseCosts","fieldId":"expenseCosts_costDate"},"value":{"kind":"FIELD","scope":"travelCosts","fieldId":"travelCosts_costDate"},"onNull":"ERROR"},
                        {"target":{"scope":"expenseCosts","fieldId":"expenseCosts_amount"},"value":{"kind":"FIELD","scope":"travelCosts","fieldId":"travelCosts_amount"},"onNull":"ERROR"},
                        """);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(travel, true);
            publishDesign(expense, false);
            var published = publishConversion(rule, null);
            var participant = context.getBean(WorkflowBusinessCatalog.class).find(SOURCE).orElseThrow();
            var service = participant.services().getFirst();
            when(workflow.submit(any())).thenAnswer(call -> {
                WorkflowSubmission.Command submission = call.getArgument(0);
                participant.prepareServiceSubmission(submission.businessId(), service);
                return ROUND;
            });
            var date = LocalDate.of(2030, 5, 1);
            long id = submitTravel(date);
            var gateway = context.getBean(BillObjectGateway.class);
            var source = gateway.read(SOURCE, 1, id);
            var row = source.entries().get("costs").getFirst();
            var push = context.getBean(BillPushService.class);
            var manual = new PushExecuteForm(SOURCE, id, 1L, source.header().version(), date, published.id(), 1, UUID.randomUUID().toString(),
                    List.of(new PushExecuteForm.Quantity("travelCosts", row.id(), "23.45")));
            push.execute(manual);
            grant(List.of("demo:office:travel:listPage", "demo:office:travel:detail", "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save"));
            var invocation = new ServiceContext(SOURCE, id, ROUND, 1L, 950L, 1L, 1L);
            var inputs = Map.<String, Object>of("travelId", Long.toString(id));
            var result = (String) participant.executeBoundService(invocation, service, inputs);
            assertThat(participant.executeBoundService(invocation, service, inputs)).isEqualTo(result);
            var generated = gateway.read(TARGET, 1, Long.parseLong(result));
            var amount = generated.entries().get("costs").getFirst().data().values().get("amount");
            assertThat(new java.math.BigDecimal((String) amount)).isEqualByComparingTo("100");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isEqualTo(2);
        });
    }

    @Test
    void submittedTravelCreatesOneExpenseForOriginalApplicantWithoutCopyingEstimatedRows() throws Exception {
        var examples = Path.of("docs", "office");
        String travel = Files.readString(examples.resolve("travel.bill.json"));
        String expense = Files.readString(examples.resolve("expense.bill.json"));
        String rule = Files.readString(examples.resolve("travel-expense.conversion.json"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(travel, true);
            publishDesign(expense, false);
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            assertThat(catalog.find(SOURCE).orElseThrow().services()).isEmpty();
            var original = publishConversion(rule, null);
            var participant = catalog.find(SOURCE).orElseThrow();
            var service = participant.services().getFirst();
            assertThat(service.key(SOURCE)).isEqualTo("demo.office.travel:createExpense");
            assertThat(service.privateToDocument()).isTrue();
            assertThat(service.writes()).isTrue();
            assertThat(service.inputs().getFirst().key()).isEqualTo("travelId");
            assertThat(service.output().key()).isEqualTo("expenseId");
            assertThat(service).isEqualTo(participant.releasedService("createExpense", "1"));
            when(workflow.submit(any())).thenAnswer(call -> {
                WorkflowSubmission.Command submission = call.getArgument(0);
                participant.prepareServiceSubmission(submission.businessId(), service);
                return ROUND;
            });
            var day = LocalDate.of(2030, 5, 1);
            long id = submitTravel(day);
            var submitted = ArgumentCaptor.forClass(WorkflowSubmission.Command.class);
            verify(workflow).submit(submitted.capture());
            var command = submitted.getValue();
            assertThat(command.variables()).containsEntry("billId", Long.toString(id));
            assertThat(jdbc.queryForObject("SELECT target_key FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", String.class, SOURCE, id)).isEqualTo(TARGET);
            // 在审批途中发布新版，下一次设计发现新版，在途节点仍解析提交时绑定的旧版。
            publishConversion(rule.replace("生成差旅报销草稿", "新版报销草稿"), original);
            var updated = catalog.find(SOURCE).orElseThrow();
            assertThat(updated.services().getFirst().revision()).isEqualTo("2");
            assertThat(updated.releasedService(service.code(), service.revision())).isEqualTo(service);
            var invocation = new ServiceContext(SOURCE, id, ROUND, 1L, 950L, 1L, 1L);
            var inputs = Map.of("travelId", command.variables().get("billId"));
            // 后台任务没有登录态。缺少报销权限时不能借审批人权限；重新授权后同轮重试仍返回同一张草稿。
            doThrow(new AssertionError("后台不可读取登录人")).when(user).getUserId();
            doThrow(new AssertionError("后台不可读取当前组织")).when(user).getOrgId();
            doThrow(new AssertionError("后台不可继承会话权限")).when(user).isAdministrator();
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, Map.of("travelId", "1")));
            grant(List.of("demo:office:travel:listPage", "demo:office:travel:detail"));
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, inputs));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isZero();
            grant(List.of("demo:office:travel:listPage", "demo:office:travel:detail", "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save"));
            var result = (String) participant.executeBoundService(invocation, service, inputs);
            assertThat(participant.executeBoundService(invocation, service, inputs)).isEqualTo(result);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push WHERE workflow_instance_id=? AND published_version=1 AND create_user=1 AND request_id IS NULL", Integer.class, ROUND)).isOne();
            participant.completed(id, ROUND, Outcome.APPROVED);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", Integer.class, SOURCE, id)).isZero();
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, inputs));

            doReturn(1L).when(user).getUserId();
            doReturn(1L).when(user).getOrgId();
            doReturn(true).when(user).isAdministrator();
            var gateway = context.getBean(BillObjectGateway.class);
            assertThat(gateway.read(SOURCE, 1, id).header().billStatus()).isEqualTo("C");
            var draft = gateway.read(TARGET, 1, Long.parseLong(result));
            assertThat(draft.header().billStatus()).isEqualTo("A");
            assertThat(draft.header().bizDate()).isEqualTo(day);
            assertThat(draft.head().values()).containsEntry("sourceNumber", command.number()).containsEntry("estimatedAmount", "123.45")
                    .containsEntry("reason", "客户走访").containsEntry("destination", "杭州");
            assertThat(draft.entries().get("costs")).isEmpty();
        });
    }
}
