package sm.domain.demo.office;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipFile;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.service.BillPushService;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.Outcome;
import sm.system.workflow.WorkflowBusiness.ServiceContext;
import sm.system.workflow.WorkflowBusinessCatalog;
import sm.system.workflow.WorkflowSubmission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 在来源事务回滚后只带 ZIP 到目标环境，业务记录由目标组织自行维护。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelMasterDataPostgresTests extends TravelSolutionFixture {
    private static final String STANDARD = "demo.office.travel_standard";
    private static final String CATEGORY = "demo.office.project_category";
    private static final String PROJECT = "demo.office.travel_project";
    private static final String RULE = "createExpense";

    @Test
    void approvalUpgradeKeepsInstalledDataAndRequiresTheMatchingConversion() throws IOException {
        var folder = Path.of("docs", "office", "master-data");
        var initial = Base64.getEncoder().encodeToString(Files.readAllBytes(folder.resolve("travel_project_suite-1.0.0.zip")));
        var upgrade = folder.resolve("travel_project_suite-1.1.0.zip");
        var content = Base64.getEncoder().encodeToString(Files.readAllBytes(upgrade));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var original = install(initial, "SUCCESS");
            var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
            assertThat(plan.lineage()).isEqualTo(original.lineage());
            assertThat(plan.previous()).isEqualTo(original.release());
            assertThat(plan.issues()).singleElement().satisfies(issue -> assertThat(issue).contains("未安装工作流领域"));
            assertThat(plan.planId()).isEmpty();
            assertThat(plan.items().stream().filter(item -> "UPDATE".equals(item.action()))).extracting(SolutionStepVO::key).containsExactlyInAnyOrder(SOURCE, RULE);
            assertThat(plan.items().stream().filter(item -> "KEEP".equals(item.action()))).hasSize(3);
        });
        // 仅校验冻结绑定。运行时能否生成报销单还取决于目标组织申请人的实时权限。
        try (var archive = new ZipFile(upgrade.toFile())) {
            var entries = archive.stream().filter(item -> item.getName().startsWith("flows/")).toList();
            assertThat(entries).hasSize(1);
            var flow = json.readTree(archive.getInputStream(entries.getFirst()));
            assertThat(flow.required("business").asString()).isEqualTo(SOURCE);
            assertThat(flow.required("businessVersion").intValue()).isEqualTo(2);
            var service = flow.at("/services/expense");
            assertThat(service.required("service").asString()).isEqualTo(SOURCE + ":" + RULE);
            assertThat(service.required("ruleVersion").intValue()).isEqualTo(2);
            assertThat(service.at("/output/key").asString()).isEqualTo("expenseId");
        }
    }

    private static String example(String file) {
        try {
            return Files.readString(Path.of("docs", "office", "master-data", file));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private String download(long id, String release) {
        var archive = context.getBean(AppSolutionService.class).download(new SolutionDownloadForm(id, release));
        return Base64.getEncoder().encodeToString(archive.content());
    }

    private SolutionPlanVO install(String content, String expected) {
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        assertThat(plan.issues()).isEmpty();
        var request = new SolutionInstallForm(content, plan.planId(), UUID.randomUUID().toString());
        var installer = context.getBean(SolutionInstallService.class);
        var result = installer.install(request);
        assertThat(result.status()).as(result.message()).isEqualTo(expected);
        assertThat(installer.install(request)).isEqualTo(result);
        assertThat(result.items()).containsExactlyElementsOf(plan.items());
        return plan;
    }

    private long create(String key, String number, Long parent, Map<String, Object> values) {
        var form = new BillSaveForm(key, 1, 1L, null, null, null, values, Map.of(), null, number, parent);
        return Long.parseLong(context.getBean(BillRuntimeService.class).save(form));
    }

    @Test
    void standaloneMasterDataUpgradesKeepLocalRecordsWithoutAWorkflowOrTravelBill() {
        var service = context.getBean(AppSolutionService.class);
        var versions = database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(example("travel_standard.bill.json"), false);
            create(STANDARD, "SOURCE", null, Map.of("name", "来源城市", "nightlyLimit", "260.00"));
            var saved = service.save(new SolutionSaveForm(null, null, "standards", "住宿标准", "demo.office", List.of(STANDARD), List.of(), List.of()));
            var first = service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "标准资料", Map.of(STANDARD, 1)));
            var designs = context.getBean(BillDesignService.class);
            var current = designs.detail(new BillDesignForm(STANDARD, null, null));
            var model = json.valueToTree(current.definition());
            ((ArrayNode) model.at("/entities/0/fields")).addObject().put("id", "note").put("key", "note").put("name", "备注")
                    .put("type", "TEXT").put("column", "note").put("maxLength", 100);
            ((ArrayNode) model.at("/layout/children/0/children")).addObject().put("id", "editorNote").put("type", "Field").put("fieldId", "note");
            var modified = designs.save(new BillDesignForm(STANDARD, current.version(), json.treeToValue(model, BillDefinitionForm.class)));
            designs.publish(new BillDesignForm(STANDARD, modified.version(), null));
            service.publish(new SolutionPublishForm(saved.id(), first.version(), "1.1.0", "增加备注", Map.of(STANDARD, 2)));
            return List.of(download(saved.id(), "1.0.0"), download(saved.id(), "1.1.0"));
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var initial = install(versions.getFirst(), "SUCCESS");
            assertThat(initial.items()).singleElement().satisfies(item -> assertThat(item.objectKind()).isEqualTo("MASTER_DATA"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_travel_standard", Integer.class)).isZero();
            long id = create(STANDARD, "HZ", null, Map.of("name", "杭州", "nightlyLimit", "380.00"));
            var upgrade = install(versions.getLast(), "SUCCESS");
            assertThat(upgrade.items()).extracting(SolutionStepVO::action).containsExactly("UPDATE");
            install(versions.getLast(), "UNCHANGED");
            var record = context.getBean(BillRuntimeService.class).detail(new BillCommandForm(STANDARD, 2, id, null));
            assertThat(record.values()).containsEntry("name", "杭州").containsEntry("nightlyLimit", "380.00");
            assertThat(record.number()).isEqualTo("HZ");
            assertThat(jdbc.queryForObject("SELECT note FROM t_demo_travel_standard WHERE id=?", String.class, id)).isNull();
        });
    }

    @Test
    void externalCategoryCannotBeSilentlyReplacedWithAnIdenticallyNamedGlobalCategory() {
        var service = context.getBean(AppSolutionService.class);
        var packageOnly = database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(example("project_category.bill.json"), false);
            publishDesign(example("travel_project.bill.json"), false);
            var saved = service.save(new SolutionSaveForm(null, null, "projects", "项目资料", "demo.office", List.of(PROJECT), List.of(), List.of()));
            service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "分类单独交付", Map.of(PROJECT, 1)));
            return download(saved.id(), "1.0.0");
        });
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var request = new SolutionPlanForm(packageOnly);
            assertThat(service.plan(request).issues()).isNotEmpty();
            publishDesign(example("project_category.bill.json").replace("ORGANIZATION", "GLOBAL"), false);
            assertThat(service.plan(request).issues()).anyMatch(issue -> issue.contains(PROJECT) && issue.contains(CATEGORY) && issue.contains("组织范围"));
            assertThat(jdbc.queryForObject("SELECT to_regclass('public.t_demo_travel_project') IS NULL", Boolean.class)).isTrue();
        });
    }

    /** 使用差旅副本校验单头合计过滤和单头向分录带入，原样板仍允许超额申请。 */
    @Test
    void selectionBranchesAndHeaderCarryShareThePersistedProjectScope() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(example("project_category.bill.json"), false);
            publishDesign(example("travel_project.bill.json"), false);
            var definition = json.readTree(example("travel.bill.json")).required("definition");
            ((ArrayNode) definition.at("/listView/advanced")).add("travelHead_destination");
            for (var entity : definition.required("entities")) {
                for (var column : entity.required("fields")) {
                    var field = (ObjectNode) column;
                    String key = field.required("id").asString();
                    if ("travelHead_project".equals(key)) {
                        field.set("rules", json.readTree("""
                            {"selection":{"applyToList":true,"base":{"match":"ALL","conditions":[{"attribute":"field:projectLimit","operator":"GE","fieldId":"travelHead_estimatedAmount"}]},
                            "branches":[{"name":"按目的地选择","enabled":true,
                            "when":{"match":"ALL","conditions":[{"attribute":"travelHead_destination","operator":"EQ","value":"杭州"}]},
                            "thenGroup":{"match":"ANY","conditions":[{"attribute":"number","operator":"EQ","value":"HZ"},{"attribute":"name","operator":"PREFIX","value":"杭州"}]},
                            "elseGroup":{"match":"ALL","conditions":[{"attribute":"number","operator":"PREFIX","value":"SH"}]}}]}}
                            """));
                    }
                    if ("travelCosts_notes".equals(key)) {
                        field.set("rules", json.readTree("""
                            {"defaultSource":"REFERENCE","defaultFieldId":"travelHead_project","referenceProperty":"name","onlyEmpty":true}
                            """));
                    }
                }
            }
            var designs = context.getBean(BillDesignService.class);
            var model = json.treeToValue(definition, BillDefinitionForm.class);
            var saved = designs.save(new BillDesignForm(null, null, model, null, null, null, null, 9));
            assertThat(saved.schemaVersion()).isEqualTo(8);
            designs.publish(new BillDesignForm(SOURCE, saved.version(), null));
            var runtime = context.getBean(BillRuntimeService.class);
            long east = create(CATEGORY, "EAST", null, Map.of("name", "华东"));
            long project = create(PROJECT, "HZ", null, Map.of("name", "杭州交付", "category", Long.toString(east), "limitAmount", "6000.00"));
            long other = create(PROJECT, "SH", null, Map.of("name", "上海交付", "category", Long.toString(east), "limitAmount", "1000.00"));
            var request = new BillReferenceForm();
            request.setObjectKey(SOURCE);
            request.setPublishedVersion(1);
            request.setFieldId("travelHead_project");
            request.setFilterValue(Map.of("travelHead_destination", "杭州", "travelHead_estimatedAmount", "6000"));
            assertThat(runtime.referenceOptions(request).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(project));
            request.setFilterValue(Map.of("travelHead_destination", "杭州", "travelHead_estimatedAmount", "6000.01"));
            assertThat(runtime.referenceOptions(request).getTotal()).isZero();
            request.setFilterValue(Map.of("travelHead_destination", "南京", "travelHead_estimatedAmount", "100"));
            assertThat(runtime.referenceOptions(request).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(other));

            var day = LocalDate.of(2030, 5, 1);
            var draft = travelDraft(day, Map.of("project", Long.toString(project)));
            var line = new java.util.LinkedHashMap<>(draft.entries().get("costs").getFirst());
            line.remove("notes");
            var cleared = new java.util.LinkedHashMap<>(line);
            cleared.put("notes", null);
            var rows = List.of(new BillSaveForm.Row(null, line), new BillSaveForm.Row(null, cleared), new BillSaveForm.Row(null, draft.entries().get("costs").getFirst()));
            long id = Long.parseLong(runtime.submit(new BillSaveForm(SOURCE, 1, 1L, null, null, day, draft.values(), Map.of("costs", rows), UUID.randomUUID())));
            var detail = runtime.detail(new BillCommandForm(SOURCE, 1, id, null));
            assertThat(detail.values()).containsEntry("applicationLimit", "6000.00");
            assertThat(detail.entries().get("costs")).extracting(row -> row.values().get("notes")).containsExactly("杭州交付", null, "高铁");
            request.setScope("LIST");
            // 列表先取授权单据实际使用过的项目，再应用明确的查询上下文。历史条件可独立回显。
            assertThat(runtime.referenceOptions(request).getTotal()).isZero();
            request.setFilterValue(Map.of("travelHead_destination", "杭州", "travelHead_estimatedAmount", "6000"));
            assertThat(runtime.referenceOptions(request).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(project));
            request.setFilterValue(null);
            request.setIds(List.of(project));
            assertThat(runtime.referenceOptions(request).getRecords()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(project));
            request.setIds(null);
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> runtime.referenceOptions(request)).isInstanceOf(BizException.class).hasMessageContaining("唯一");
            var forged = travelDraft(day, Map.of("project", Long.toString(other)));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> runtime.submit(new BillSaveForm(SOURCE, 1, 1L, null, null, day, forged.values(), Map.of("costs", rows), UUID.randomUUID())))
                    .isInstanceOf(BizException.class).hasMessageContaining("选择范围");
            // 旧编辑器即使带回最新草稿版本，缺少新格式能力也不能覆盖已保存的联动条件。
            var oldModel = (ObjectNode) json.readTree(example("travel.bill.json")).required("definition");
            oldModel.remove("listView");
            var oldDefinition = json.treeToValue(oldModel, BillDefinitionForm.class);
            var current = designs.detail(new BillDesignForm(SOURCE, null, null));
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> designs.save(new BillDesignForm(SOURCE, current.version(), oldDefinition)))
                    .isInstanceOf(BizException.class).hasMessageContaining("编辑器");
        });
    }

    @Test
    void projectLimitQueryFollowsCurrentReferenceWhileTheApplicationKeepsItsSnapshot() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(example("project_category.bill.json"), false);
            publishDesign(example("travel_project.bill.json"), false);
            publishDesign(example("travel.bill.json"), false);
            long east = create(CATEGORY, "EAST", null, Map.of("name", "华东实施"));
            long project = create(PROJECT, "HZ", null, Map.of("name", "杭州交付", "category", Long.toString(east), "limitAmount", "6000.00"));
            long id = submitTravel(LocalDate.of(2030, 5, 1), Map.of("project", Long.toString(project)));
            var runtime = context.getBean(BillRuntimeService.class);
            var list = new BillListForm();
            list.setObjectKey(SOURCE);
            list.setPublishedVersion(1);
            list.setFilters("""
                    [{"field":"travelHead_project.field:projectLimit","operator":"EQ","value":"6000"}]
                    """);
            assertThat(runtime.listPage(list).getRecords()).singleElement().satisfies(row -> assertThat(row.id()).isEqualTo(id));
            var before = runtime.detail(new BillCommandForm(PROJECT, 1, project, null));
            runtime.save(new BillSaveForm(PROJECT, 1, 1L, project, before.version(), null,
                    Map.of("name", "杭州二期", "category", Long.toString(east), "limitAmount", "8600.00"), Map.of(), null, "HZ", null));
            assertThat(runtime.listPage(list).getTotal()).isZero();
            list.setFilters("""
                    [{"field":"col:currentLimit","operator":"EQ","value":"8600"},
                     {"field":"col:colApplicationLimit","operator":"EQ","value":"6000"}]
                    """);
            assertThat(runtime.listPage(list).getRecords()).singleElement().satisfies(row -> {
                assertThat(row.id()).isEqualTo(id);
                assertThat(row.values()).containsEntry("applicationLimit", "6000.00");
                assertThat(row.labels()).containsEntry("project.field:projectLimit", "8600.00");
            });
            // 停用影响新选择，已使用的资料仍能按当前属性查询和回显。
            var changed = runtime.detail(new BillCommandForm(PROJECT, 1, project, null));
            runtime.disable(new MasterDataStateForm(PROJECT, 1, 1L, project, changed.version()));
            assertThat(runtime.listPage(list).getRecords()).singleElement().satisfies(row -> assertThat(row.labels()).containsEntry("project.disabled", "true"));
        });
    }

    private String mixedPackage() {
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(example("project_category.bill.json"), false);
            publishDesign(example("travel_project.bill.json"), false);
            publishDesign(example("travel.bill.json"), false);
            publishDesign(example("expense.bill.json"), false);
            publishConversion(example("travel-expense.conversion.json"), null);
            var service = context.getBean(AppSolutionService.class);
            assertThat(service.catalog().bills()).filteredOn(item -> PROJECT.equals(item.key())).singleElement().satisfies(item -> {
                assertThat(item.objectKind()).isEqualTo("MASTER_DATA");
                assertThat(item.references()).containsExactly(CATEGORY);
            });
            var saved = service.save(new SolutionSaveForm(null, null, "travel_projects", "项目差旅", "demo.office",
                    List.of(TARGET, SOURCE, PROJECT, CATEGORY), List.of(RULE), List.of()));
            service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "申请与报销共用项目",
                    Map.of(SOURCE, 1, TARGET, 1, CATEGORY, 1, PROJECT, 1, RULE, 1)));
            return download(saved.id(), "1.0.0");
        });
    }

    @Test
    void automaticPushWaitsForProjectReferencePermissionThenReusesTheApplicantAndApprovalRound() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(example("project_category.bill.json"), false);
            publishDesign(example("travel_project.bill.json"), false);
            publishDesign(example("travel.bill.json"), true);
            publishDesign(example("expense.bill.json"), false);
            publishConversion(example("travel-expense.conversion.json"), null);
            long east = create(CATEGORY, "EAST", null, Map.of("name", "华东实施"));
            long project = create(PROJECT, "HZ", null, Map.of("name", "杭州交付", "category", Long.toString(east), "limitAmount", "6000.00"));
            var catalog = context.getBean(WorkflowBusinessCatalog.class);
            assertThat(catalog.find(PROJECT)).isEmpty();
            var participant = catalog.find(SOURCE).orElseThrow();
            var service = participant.releasedService(RULE, "1");
            long round = 98002L;
            when(workflow.submit(any())).thenAnswer(call -> {
                WorkflowSubmission.Command command = call.getArgument(0);
                participant.prepareServiceSubmission(command.businessId(), service);
                return round;
            });
            long travel = submitTravel(LocalDate.of(2030, 5, 1), Map.of("project", Long.toString(project)));
            var invocation = new ServiceContext(SOURCE, travel, round, 1L, 950L, 1L, 1L);
            Map<String, Object> inputs = Map.of("travelId", Long.toString(travel));
            // 已有源、目标单据权限，仍须检查申请人当前的资料引用权。失败后保留本轮审批供工作流恢复。
            var permissions = new java.util.ArrayList<>(List.of("demo:office:travel:listPage", "demo:office:travel:detail",
                    "demo:office:expense:listPage", "demo:office:expense:detail", "demo:office:expense:save", "demo:office:project_category:reference"));
            grant(List.copyOf(permissions));
            assertThrows(BizException.class, () -> participant.executeBoundService(invocation, service, inputs));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense", Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_push WHERE workflow_instance_id=?", Integer.class, round)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_bill_approval_target WHERE object_key=? AND bill_id=?", Integer.class, SOURCE, travel)).isOne();
            permissions.add("demo:office:travel_project:reference");
            grant(List.copyOf(permissions));
            var otherOrg = new ServiceContext(SOURCE, travel, round, 2L, 950L, 1L, 1L);
            assertThrows(BizException.class, () -> participant.executeBoundService(otherOrg, service, inputs));
            String result = (String) participant.executeBoundService(invocation, service, inputs);
            assertThat(participant.executeBoundService(invocation, service, inputs)).isEqualTo(result);
            participant.completed(travel, round, Outcome.APPROVED);
            var draft = context.getBean(BillObjectGateway.class).read(TARGET, 1, Long.parseLong(result));
            assertThat(draft.head().values()).containsEntry("project", Long.toString(project)).containsEntry("applicationLimit", "6000.00");
            assertThat(draft.entries().get("costs")).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_expense WHERE org_id=1 AND create_user=1", Integer.class)).isOne();
        });
    }

    /** 对重新制作的方案和已交付的原包执行相同业务验证，避免样板与安装端各自演进后失配。 */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void mixedPackageInstallsInDependencyOrderAndPushesTheRecordedLimitWithoutCopyingCostRows(boolean delivered) throws IOException {
        var content = delivered ? Base64.getEncoder().encodeToString(Files.readAllBytes(Path.of("docs", "office", "master-data", "travel_project_suite-1.0.0.zip"))) : mixedPackage();
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var plan = install(content, "SUCCESS");
            assertThat(plan.application()).isEqualTo("demo.office");
            assertThat(plan.directory()).isNull();
            assertThat(plan.release()).isEqualTo("1.0.0");
            assertThat(plan.items()).extracting(SolutionStepVO::key).containsExactly(CATEGORY, PROJECT, TARGET, SOURCE, RULE);
            assertThat(plan.items()).extracting(SolutionStepVO::objectKind).containsExactly("MASTER_DATA", "MASTER_DATA", "BILL", "BILL", null);
            var runtime = context.getBean(BillRuntimeService.class);
            long root = create(CATEGORY, "DELIVERY", null, Map.of("name", "客户交付"));
            long east = create(CATEGORY, "EAST", root, Map.of("name", "华东实施"));
            long south = create(CATEGORY, "SOUTH", root, Map.of("name", "华南实施"));
            long project = create(PROJECT, "HZ", null, Map.of("name", "杭州交付", "category", Long.toString(east), "limitAmount", "6000.00"));
            var tree = runtime.tree(new BillTreeForm(SOURCE, 1, "travelHead_project", false));
            assertThat(tree.structure()).isEqualTo("GROUPED");
            assertThat(tree.nodes()).extracting(BillTreeVO.Node::id).containsExactlyInAnyOrder(root, east, south);
            var request = new BillReferenceForm();
            request.setObjectKey(SOURCE);
            request.setPublishedVersion(1);
            request.setFieldId("travelHead_project");
            request.setTreeNodeId(south);
            assertThat(runtime.referenceOptions(request).getRecords()).isEmpty();
            request.setTreeNodeId(root);
            assertThat(runtime.referenceOptions(request).getRecords()).singleElement().satisfies(option -> {
                assertThat(option.id()).isEqualTo(project);
                assertThat(option.properties()).containsOnlyKeys("field:projectLimit").containsEntry("field:projectLimit", "6000.00");
            });

            var day = LocalDate.of(2030, 5, 1);
            long id = submitTravel(day, Map.of("project", Long.toString(project)));
            var gateway = context.getBean(BillObjectGateway.class);
            var travel = gateway.read(SOURCE, 1, id);
            assertThat(travel.head().values()).containsEntry("applicationLimit", "6000.00");
            var before = runtime.detail(new BillCommandForm(PROJECT, 1, project, null));
            runtime.save(new BillSaveForm(PROJECT, 1, 1L, project, before.version(), null,
                    Map.of("name", "杭州二期", "category", Long.toString(east), "limitAmount", "8600.00"), Map.of(), null, "HZ", null));
            long rule = jdbc.queryForObject("SELECT id FROM t_sys_bill_conversion WHERE number='createExpense'", Long.class);
            var pushed = context.getBean(BillPushService.class).execute(new PushExecuteForm(SOURCE, id, 1L, travel.header().version(), day, rule, 1, UUID.randomUUID().toString()));
            var draft = gateway.read(TARGET, 1, pushed.id());
            assertThat(draft.head().values()).containsEntry("project", Long.toString(project)).containsEntry("applicationLimit", "6000.00");
            assertThat(draft.entries().get("costs")).isEmpty();
            // 直接从安装后的申请列表比较当前值和快照。再次申请时应带入新上限。
            long next = submitTravel(day, Map.of("project", Long.toString(project)));
            assertThat(gateway.read(SOURCE, 1, next).head().values()).containsEntry("applicationLimit", "8600.00");
            var list = new BillListForm();
            list.setObjectKey(SOURCE);
            list.setPublishedVersion(1);
            list.setFilters("""
                    [{"field":"travelHead_project.field:projectLimit","operator":"GT","value":"8000"},
                     {"field":"col:colApplicationLimit","operator":"EQ","value":"6000"}]
                    """);
            assertThat(runtime.listPage(list).getRecords()).singleElement().satisfies(row -> {
                assertThat(row.id()).isEqualTo(id);
                assertThat(row.labels()).containsEntry("project.field:projectLimit", "8600.00");
            });
            var changed = runtime.detail(new BillCommandForm(PROJECT, 1, project, null));
            runtime.disable(new MasterDataStateForm(PROJECT, 1, 1L, project, changed.version()));
            assertThat(runtime.referenceOptions(request).getRecords()).isEmpty();
            assertThat(runtime.detail(new BillCommandForm(TARGET, 1, pushed.id(), null)).values()).containsEntry("applicationLimit", "6000.00");
        });
    }
}
