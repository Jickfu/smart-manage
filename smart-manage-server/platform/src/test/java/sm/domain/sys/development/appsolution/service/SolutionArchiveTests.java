package sm.domain.sys.development.appsolution.service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.report.contract.HomeLayout;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.contract.ReportDelivery.Published;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** 以发布器生成的 ZIP 为样本，只改动每个用例关心的清单项或文件。 */
class SolutionArchiveTests {
    private static final String HEADER = "manifest.json";
    private static final String TRAVEL = "bills/demo.office.travel.json";
    private static final String RULE = "conversions/createExpense.json";
    private static final String LINEAGE = "572a534b-263a-4c55-beac-160dc7bb3701";
    private final JsonMapper json = JsonMapper.builder().build();
    private final SolutionArchive archive = new SolutionArchive(json);

    @Test
    void handoverShowsTheOriginalArtifactWithoutLocalDatabaseIdsOrInternalDefinitions() {
        var bytes = export();
        var file = SolutionHandover.describe(archive.parse(bytes));
        assertThat(file.filename()).isEqualTo("travel-1.10.0-handover.txt");
        assertThat(new String(file.content(), java.nio.charset.StandardCharsets.UTF_8))
                .contains(LINEAGE, SolutionArchive.hash(bytes), "差旅样板", "demo.office.travel V8 → demo.office.expense V3", "不携带应用目录")
                .doesNotContain("objectKey", "schemaVersion");
    }

    @Test
    void handoverRequiresDisabledBindingsToBeRegisteredWithoutAskingForRuntimeGrants() throws IOException {
        var files = files();
        var manifest = (ObjectNode) json.readTree(files.get(HEADER));
        var bill = (ObjectNode) json.readTree(files.get(TRAVEL));
        var commands = bill.putArray("commands");
        commands.addObject().put("id", "estimate").put("operation", "custom").put("enabled", false).put("handler", "estimate.v1")
                .putArray("steps").addObject().put("id", "convert").put("handler", "convert.v2");
        commands.addObject().put("id", "check").put("operation", "custom").put("enabled", true).put("handler", "check.v1");
        bill.putArray("plugins").addObject().put("key", "travel.v1").put("enabled", false);
        files.put(TRAVEL, json.writeValueAsBytes(bill));
        ((ObjectNode) manifest.at("/members/0")).put("schemaVersion", 11).put("digest", SolutionArchive.hash(files.get(TRAVEL)));
        var rule = (ObjectNode) json.readTree(files.get(RULE));
        rule.putArray("plugins").addObject().put("key", "expense.v2").put("enabled", false);
        files.put(RULE, json.writeValueAsBytes(rule));
        ((ObjectNode) manifest.at("/members/2")).put("digest", SolutionArchive.hash(files.get(RULE)));
        files.put(HEADER, json.writeValueAsBytes(manifest));

        var file = SolutionHandover.describe(archive.parse(zip(files)));
        String disabled = "（已停用，仍须登记，无需为此启用或授权）";
        assertThat(new String(file.content(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("操作 estimate · 核对处理器 estimate.v1" + disabled, "操作 estimate · 服务步骤 convert · convert.v2" + disabled,
                        "demo.office.travel · 核对插件 travel.v1" + disabled, "createExpense · 核对插件 expense.v2" + disabled,
                        "操作 check · 授权并核对处理器 check.v1")
                .doesNotContain("授权并核对处理器 estimate.v1", "check.v1" + disabled);
    }

    @Test
    void cycleExplainsTheLoopWithoutListingUnrelatedDependents() {
        var blocked = Map.of("consumer", Set.of("left"), "left", Set.of("right"), "right", Set.of("left"));
        var error = assertThrows(BizException.class, () -> SolutionPlanner.order(blocked, key -> key));
        assertThat(error.getMsg()).contains("left → right → left").doesNotContain("consumer");
    }

    @Test
    void exportsReproducibleDefinitionsWithOriginalVersionsAndNoDatabaseIds() {
        var bytes = export();
        assertThat(bytes).isEqualTo(export());
        var bundle = archive.read(Base64.getEncoder().encodeToString(bytes));
        assertThat(bundle.digest()).isEqualTo(SolutionArchive.hash(bytes));
        var manifest = bundle.manifest();
        assertThat(manifest.lineage()).isEqualTo(LINEAGE);
        assertThat(manifest.release()).isEqualTo("1.10.0");
        assertThat(manifest.selection().bills()).containsExactly("demo.office.expense", "demo.office.travel");
        assertThat(bundle.definitions()).containsOnlyKeys(TRAVEL, "bills/demo.office.expense.json", RULE);
        var resource = bundle.rule(manifest.ofKind(SolutionPackage.RULE).getFirst());
        assertThat(resource.item()).isEqualTo(new ConversionDelivery.Item("createExpense", "生成报销", "demo.office.travel", "demo.office.expense", 8, 3, 4, false, null));
        assertThat(json.valueToTree(manifest).has("id")).isFalse();
    }

    @Test
    void enforcesMinimumFormatForReferenceFiltersAndTimeFieldsDuringDelivery() throws IOException {
        var files = files();
        var manifest = (ObjectNode) json.readTree(files.get(HEADER));
        var member = (ObjectNode) manifest.path("members").path(0);
        var body = (ObjectNode) json.readTree(files.get(TRAVEL));
        var field = body.putArray("entities").addObject().putArray("fields").addObject();
        field.put("type", "USER").putObject("rules").putObject("selection").putObject("base")
                .put("match", "ALL").putArray("conditions").addObject().put("operator", "PREFIX").put("attribute", "name").put("value", "张");
        files.put(TRAVEL, json.writeValueAsBytes(body));
        member.put("digest", SolutionArchive.hash(files.get(TRAVEL)));
        files.put(HEADER, json.writeValueAsBytes(manifest));
        rejected(files, "格式号");
        member.put("schemaVersion", 8);
        files.put(HEADER, json.writeValueAsBytes(manifest));
        assertThat(archive.parse(zip(files)).manifest().members().getFirst().schemaVersion()).isEqualTo(8);

        // 保留同一套单据身份，资料使用独立格式号，不能继续充当转换规则端点。
        files.remove(RULE);
        ((tools.jackson.databind.node.ArrayNode) manifest.path("members")).remove(2);
        field.remove("rules");
        field.put("type", "DATETIME");
        body.putObject("masterData").put("structure", "FLAT").put("scope", "ORGANIZATION");
        files.put(TRAVEL, json.writeValueAsBytes(body));
        member.put("digest", SolutionArchive.hash(files.get(TRAVEL))).put("schemaVersion", 9);
        files.put(HEADER, json.writeValueAsBytes(manifest));
        assertThat(archive.parse(zip(files)).manifest().members().getFirst().objectKind()).isEqualTo("MASTER_DATA");
    }

    @Test
    void masterDataUsesTheSharedDesignIdentityButCannotMasqueradeAsABillOrARuleEndpoint() throws IOException {
        var files = files();
        var manifest = (ObjectNode) json.readTree(files.get(HEADER));
        var member = (ObjectNode) manifest.path("members").path(0);
        member.put("schemaVersion", 3);
        files.put(HEADER, json.writeValueAsBytes(manifest));
        rejected(files, "格式号");

        var body = (ObjectNode) json.readTree(files.get(TRAVEL));
        body.putObject("masterData").put("structure", "TREE").put("scope", "ORGANIZATION");
        files.put(TRAVEL, json.writeValueAsBytes(body));
        member.put("digest", SolutionArchive.hash(files.get(TRAVEL)));
        files.put(HEADER, json.writeValueAsBytes(manifest));
        rejected(files, "规则两端");

        files.remove(RULE);
        ((tools.jackson.databind.node.ArrayNode) manifest.path("members")).remove(2);
        files.put(HEADER, json.writeValueAsBytes(manifest));
        var design = archive.parse(zip(files)).manifest().members().getFirst();
        assertThat(design.objectKind()).isEqualTo("MASTER_DATA");
        assertThat(design.kind()).isEqualTo(SolutionPackage.BILL);
        assertThat(design.path()).isEqualTo(TRAVEL);
        var references = (ObjectNode) member.path("referenceSources");
        references.put("demo.office.region", "CODE_MASTER_DATA:FLAT:GLOBAL");
        files.put(HEADER, json.writeValueAsBytes(manifest));
        assertThat(archive.parse(zip(files)).manifest().members().getFirst().referenceSources())
                .containsEntry("demo.office.region", "CODE_MASTER_DATA:FLAT:GLOBAL");
        for (var unsupported : List.of("MASTER_DATA:TREE:UNSUPPORTED", "CODE_MASTER_DATA:TREE:GLOBAL")) {
            references.put("demo.office.region", unsupported);
            files.put(HEADER, json.writeValueAsBytes(manifest));
            rejected(files, "引用来源");
        }
    }

    @Test
    void rejectsMissingOrModifiedResourcesBeforeLoadingTheDefinition() throws IOException {
        var files = files();
        files.remove(TRAVEL);
        rejected(files, TRAVEL);
        files.put(TRAVEL, new byte[]{1, 2, 3});
        rejected(files, "摘要");
        files.remove(HEADER);
        rejected(files, HEADER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../manifest.json", "/bills/injected.json", "bills/../fake.json", "bills\\extra.json", "payload.sql"})
    void rejectsFilesOutsideTheAllowedResourcePaths(String path) throws IOException {
        var files = files();
        files.put(path, new byte[0]);
        rejected(files, "路径");
    }

    @Test
    void rejectsUnlistedFilesAndTruncatedArchives() throws IOException {
        var files = files();
        files.put("bills/demo.office.leave.json", new byte[0]);
        rejected(files, "未声明");
        var bytes = export();
        assertThrows(BizException.class, () -> archive.parse(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(BizException.class, () -> archive.read("invalid!"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"formatVersion", "version", "schemaVersion"})
    void requiresIntegerTokensForEveryVersionField(String property) throws IOException {
        var files = files();
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        var owner = "formatVersion".equals(property) ? header : (ObjectNode) header.path("members").path(0);
        int original = owner.path(property).intValue();
        for (var value : List.of(json.valueToTree(String.valueOf(original)), json.valueToTree(original + 0.25), json.readTree("null"))) {
            owner.set(property, value);
            files.put(HEADER, json.writeValueAsBytes(header));
            assertThrows(BizException.class, () -> archive.parse(zip(files)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "[]", "[null]"})
    void rejectsNullOrEmptyResourceLists(String value) throws IOException {
        var files = files();
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        header.set("members", json.readTree(value));
        files.put(HEADER, json.writeValueAsBytes(header));
        assertThrows(BizException.class, () -> archive.parse(zip(files)));
    }

    @Test
    void rejectsAStaleRuleEvenWhenTheFileDigestMatches() throws IOException {
        var files = files();
        var rule = (ObjectNode) json.readTree(files.get(RULE));
        ((ObjectNode) rule.path("source")).put("version", 7);
        byte[] changed = json.writeValueAsBytes(rule);
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        for (var member : header.path("members")) {
            if ("createExpense".equals(member.path("key").asString())) {
                ((ObjectNode) member).put("digest", SolutionArchive.hash(changed));
            }
        }
        files.put(HEADER, json.writeValueAsBytes(header));
        files.put(RULE, changed);
        rejected(files, "规则两端");
    }

    @Test
    void limitsCompressedInputAndActualExpandedBytesAcrossEntries() throws IOException {
        assertThrows(BizException.class, () -> archive.read("A".repeat(2_800_000)));
        var files = files();
        // 两个条目各自小于展开限制。高压缩率下也必须按整个方案实际读出的总量计数。
        byte[] body = new byte[6 * 1024 * 1024 + 1];
        files.put(TRAVEL, body);
        files.put(RULE, body);
        rejected(files, "12 MiB");
    }

    @Test
    void comparesVersionPartsNumericallyAndRejectsAmbiguousVersions() {
        assertThat(SolutionChecks.compare("1.10.0", "1.9.99")).isPositive();
        assertThat(SolutionChecks.compare("2.0.0", "10.0.0")).isNegative();
        assertThat(SolutionChecks.compare("1.10.11", "1.10.2")).isPositive();
        assertThat(SolutionChecks.compare("1.0.0", "1.0.0")).isZero();
        for (var release : List.of("1.0", "01.0.0", "1.0.-1", "1.0.0.0", "999999999.0.0", "1.0.0-rc")) {
            assertThrows(BizException.class, () -> SolutionChecks.release(release));
        }
    }

    @Test
    void formatTwoIsExplicitAndNeverTreatsFlowCodesAsPathsOrRuleKeys() throws IOException {
        var flow = new SolutionArchive.Flow("createExpense", "出差审批", 3, "{}");
        var chinese = new SolutionArchive.Flow("差旅/办事处", "差旅审批", 7, "{}");
        var bytes = export(List.of(flow, chinese));
        var bundle = archive.parse(bytes);
        var manifest = bundle.manifest();
        assertThat(manifest.formatVersion()).isEqualTo(2);
        assertThat(manifest.selection().flows()).extracting(item -> item.version()).containsExactly(3, 7);
        assertThat(manifest.members()).extracting(manifest::confirmationKey)
                .contains("RULE:createExpense", "FLOW:createExpense", "FLOW:差旅/办事处");
        assertThat(manifest.ofKind(SolutionPackage.FLOW)).allSatisfy(item -> {
            assertThat(item.path()).matches("flows/[0-9a-f]{64}\\.json");
            assertThat(bundle.definition(item).isObject()).isTrue();
        });
        var files = files(bytes);
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        header.put("formatVersion", 1);
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "流程成员");
        assertThrows(BizException.class, () -> export(List.of(flow, new SolutionArchive.Flow(flow.key(), flow.name(), 4, "{}"))));
    }

    @Test
    void flowNameUsesTheDesignersFullLengthLimit() {
        var flow = new SolutionArchive.Flow("approval", "审".repeat(120), 1, "{}");
        assertThat(archive.parse(export(List.of(flow))).manifest().ofKind(SolutionPackage.FLOW).getFirst().name()).isEqualTo(flow.name());
        assertThrows(BizException.class, () -> export(List.of(new SolutionArchive.Flow(flow.key(), flow.name() + "批", 1, "{}"))));
    }

    @Test
    void oldDraftWithoutFlowSelectionStillProducesAnOrdinaryPackage() {
        var selection = json.readValue("""
                {"bills":["demo.office.travel"], "rules":[]}
                """, SolutionChecks.Selection.class);
        assertThat(selection.flows()).isEmpty();
        assertThat(selection.reports()).isEmpty();
        assertThat(json.valueToTree(selection).has("reports")).isFalse();
        assertThat(archive.parse(export()).manifest().hasFlows()).isFalse();
    }

    private byte[] export() {
        return export(List.of());
    }

    private byte[] export(List<SolutionArchive.Flow> flows) {
        return export(flows, null);
    }

    private byte[] statistics(boolean includeDirectory) {
        var solution = new AppSolutionEntity();
        solution.setNumber("expenses");
        solution.setName("费用分析");
        solution.setApplication("demo.office");
        solution.setLineage(LINEAGE);
        var bill = new BillDelivery.Snapshot("demo.office.expense", "差旅报销", 3, """
                {"objectKey":"demo.office.expense","name":"差旅报销"}
                """, Map.of(), false, 2);
        var report = new ReportDefinition("demo.office.analysis", "报销统计", bill.objectKey(), 3, "actual", "DECIMAL", 2, "元", "STATUS", List.of(), "MONTH");
        var home = new HomeLayout(List.of(new HomeLayout.Card(report.reportKey(), "报销金额", "TOTAL", 2)));
        var directory = new SolutionDirectory(new SolutionDirectory.Application("office", "办公", "app", "#165dff", 1, null),
                List.of(new SolutionDirectory.Menu("expense", bill.name(), null, bill.objectKey(), "demo:office:expense:listPage", null, null, 1, true),
                        new SolutionDirectory.Menu("analysis", report.name(), null, report.reportKey(), "demo:office:analysis:query", null, null, 2, true)));
        return archive.create(solution, "1.0.0", "", List.of(bill), List.of(), List.of(), includeDirectory ? directory : null,
                List.of(new Published<>(4, report, false)), includeDirectory ? new Published<>(2, home, false) : null);
    }

    @Test
    void reportsRequireFormatFourAndHomeRequiresTheConfirmedDirectory() throws IOException {
        var ordinary = archive.parse(statistics(false));
        assertThat(ordinary.manifest().formatVersion()).isEqualTo(4);
        assertThat(ordinary.manifest().selection().reports()).containsExactly("demo.office.analysis");
        assertThat(ordinary.manifest().members()).extracting(ordinary.manifest()::confirmationKey).containsExactly("BILL:demo.office.expense", "REPORT:demo.office.analysis");
        assertThat(ordinary.home()).isNull();
        var bytes = statistics(true);
        var packaged = archive.parse(bytes);
        assertThat(packaged.manifest().formatVersion()).isEqualTo(4);
        assertThat(packaged.home().cards()).extracting(HomeLayout.Card::reportKey).containsExactly("demo.office.analysis");
        var files = files(bytes);
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        header.put("formatVersion", 3);
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "报表或首页");
        header.put("formatVersion", 4);
        ((ObjectNode) header.at("/directory/menus/1")).put("permission", "demo:office:analysis:listPage");
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "报表查询权限");
        header.remove("directory");
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "首页须随");
    }

    @Test
    void matchingDigestsCannotHideStaleSourceVersionsOrMissingHomeReports() throws IOException {
        var files = files(statistics(true));
        var header = (ObjectNode) json.readTree(files.get(HEADER));
        String path = "reports/demo.office.analysis.json";
        var report = (ObjectNode) json.readTree(files.get(path));
        files.put(path, json.writeValueAsBytes(report.put("sourceVersion", 2)));
        ((ObjectNode) header.at("/members/1")).put("digest", SolutionArchive.hash(files.get(path)));
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "包内同版本");
        files.put(path, json.writeValueAsBytes(report.put("sourceVersion", 3)));
        ((ObjectNode) header.at("/members/1")).put("digest", SolutionArchive.hash(files.get(path)));
        var home = json.readTree(files.get("home.json"));
        ((ObjectNode) home.at("/cards/0")).put("reportKey", "demo.office.other");
        files.put("home.json", json.writeValueAsBytes(home));
        ((ObjectNode) header.at("/members/2")).put("digest", SolutionArchive.hash(files.get("home.json")));
        files.put(HEADER, json.writeValueAsBytes(header));
        rejected(files, "同一方案的报表");
    }

    @Test
    void reportsCannotCrossApplicationsOrShareFeatureKeysWithBills() {
        String bill = "demo.office.expense";
        assertThrows(BizException.class, () -> new SolutionChecks.Selection(List.of(bill), List.of(), List.of(), List.of(bill)));
        var selection = new SolutionChecks.Selection(List.of(bill), List.of(), List.of(), List.of("demo.other.expense"));
        assertThrows(BizException.class, () -> selection.verify("demo.office"));
    }

    @Test
    void externalReportMenuRequiresFormatFourWithoutAddingAReportMember() throws IOException {
        var directory = new SolutionDirectory(new SolutionDirectory.Application("office", "办公样板", "app", "#165dff", 1, null),
                List.of(new SolutionDirectory.Menu("travel", "出差申请", null, "demo.office.travel", "demo:office:travel:listPage", null, null, 1, true),
                        new SolutionDirectory.Menu("expense", "差旅报销", null, "demo.office.expense", "demo:office:expense:listPage", null, null, 2, true),
                        new SolutionDirectory.Menu("cost_overview", "费用分析", null, "demo.office.analysis", "demo:office:analysis:query", null, null, 3, true)));
        var content = export(List.of(), directory);
        var manifest = archive.parse(content).manifest();
        assertThat(manifest.formatVersion()).isEqualTo(4);
        assertThat(manifest.directory().reportKeys()).containsExactly("demo.office.analysis");
        assertThat(manifest.selection().reports()).isEmpty();
        var modified = files(content);
        var header = (ObjectNode) json.readTree(modified.get(HEADER));
        modified.put(HEADER, json.writeValueAsBytes(header.put("formatVersion", 3)));
        rejected(modified, "报表或首页");
        header.put("formatVersion", 4);
        var alias = (ObjectNode) header.at("/directory/menus/2");
        alias.put("number", "analysis");
        modified.put(HEADER, json.writeValueAsBytes(header));
        rejected(modified, "默认入口");
        alias.put("number", "cost_overview").put("objectKey", "demo.office.travel").put("permission", "demo:office:travel:query");
        modified.put(HEADER, json.writeValueAsBytes(header));
        rejected(modified, "列表权限");
    }

    @Test
    void directoryFormatSeparatesFlowPresenceAndConfirmsTypedKeys() throws IOException {
        var directory = new SolutionDirectory(new SolutionDirectory.Application("office", "办公样板", "app", "#165dff", 1, null),
                List.of(new SolutionDirectory.Menu("travel", "出差申请", null, "demo.office.travel", "demo:office:travel:listPage", null, null, 1, true),
                        new SolutionDirectory.Menu("expense", "差旅报销", null, "demo.office.expense", "demo:office:expense:listPage", null, null, 2, false)));
        var content = export(List.of(), directory);
        var manifest = archive.parse(content).manifest();
        assertThat(manifest.formatVersion()).isEqualTo(3);
        assertThat(manifest.hasFlows()).isFalse();
        assertThat(manifest.directory()).isEqualTo(directory);
        assertThat(manifest.members()).extracting(manifest::confirmationKey).contains("RULE:createExpense", "BILL:demo.office.expense");
        var flow = new SolutionArchive.Flow("createExpense", "出差审批", 2, "{}");
        var reviewed = archive.parse(export(List.of(flow), directory)).manifest();
        assertThat(reviewed.formatVersion()).isEqualTo(3);
        assertThat(reviewed.hasFlows()).isTrue();
        assertThat(reviewed.members()).extracting(reviewed::confirmationKey).contains("RULE:createExpense", "FLOW:createExpense");
        var modified = files(content);
        var header = (ObjectNode) json.readTree(modified.get(HEADER));
        header.put("formatVersion", 1);
        modified.put(HEADER, json.writeValueAsBytes(header));
        rejected(modified, "目录声明");
        header.put("formatVersion", 3);
        var first = (ObjectNode) header.at("/directory/menus/0");
        first.put("parent", "other");
        modified.put(HEADER, json.writeValueAsBytes(header));
        rejected(modified, "上级分组");
        first.remove("parent");
        first.put("permission", "demo:office:expense:listPage");
        modified.put(HEADER, json.writeValueAsBytes(header));
        rejected(modified, "列表权限");
    }

    @Test
    void mixedConversionCarriesAnExternalContractWithoutManagingItsCodeTable() throws IOException {
        var solution = new AppSolutionEntity();
        solution.setNumber("purchase");
        solution.setName("采购管理");
        solution.setApplication("demo.office");
        solution.setLineage(LINEAGE);
        var source = new BillDelivery.Snapshot("demo.office.request", "需求单", 1, """
                {"objectKey":"demo.office.request","name":"需求单"}
                """, Map.of(), false, 2);
        String code = "demo.procurement.purchase-requisition";
        var item = new ConversionDelivery.Item("purchase", "生成采购申请", source.objectKey(), code, 1, 2, 3, false, code);
        var rule = new ConversionDelivery.Resource(item, """
                {"schemaVersion":1,"source":{"objectKey":"demo.office.request","version":1},"target":{"objectKey":"demo.procurement.purchase-requisition","version":2}}
                """, Map.of(code, "CODE:ROWS:CREATE_DRAFT,PREPARE_DRAFT,QUERY,READ,ROW_RECEIPT"));
        var bytes = archive.create(solution, "1.0.0", "采购样例", List.of(source), List.of(rule), List.of(), null);
        var bundle = archive.parse(bytes);
        assertThat(bundle.manifest().selection().bills()).containsExactly(source.objectKey());
        var external = bundle.rule(bundle.manifest().ofKind(SolutionPackage.RULE).getFirst());
        assertThat(external.item()).isEqualTo(item);
        assertThat(external.externalCodes()).isEqualTo(rule.externalCodes());
        assertThat(new String(SolutionHandover.describe(bundle).content(), java.nio.charset.StandardCharsets.UTF_8))
                .contains(code + " V2", "CODE:ROWS:CREATE_DRAFT,PREPARE_DRAFT,QUERY,READ,ROW_RECEIPT");
        var altered = files(bytes);
        var manifest = (ObjectNode) json.readTree(altered.get(HEADER));
        ((ObjectNode) manifest.at("/members/1/referenceSources")).remove(code);
        altered.put(HEADER, json.writeValueAsBytes(manifest));
        rejected(altered, "规则两端");
    }

    private byte[] export(List<SolutionArchive.Flow> flows, SolutionDirectory directory) {
        var solution = new AppSolutionEntity();
        solution.setId(9001L);
        solution.setNumber("travel");
        solution.setName("差旅管理");
        solution.setApplication("demo.office");
        solution.setLineage(LINEAGE);
        var trip = new BillDelivery.Snapshot("demo.office.travel", "出差申请", 8, """
                {"objectKey":"demo.office.travel","name":"出差申请"}
                """, Map.of(), false, 2);
        var expense = new BillDelivery.Snapshot("demo.office.expense", "差旅报销", 3, """
                {"objectKey":"demo.office.expense","name":"差旅报销"}
                """, Map.of(), false, 2);
        var key = new ConversionDelivery.Item("createExpense", "生成报销", trip.objectKey(), expense.objectKey(), 8, 3, 4, false, null);
        var rule = new ConversionDelivery.Resource(key, """
                {"schemaVersion":1,"source":{"objectKey":"demo.office.travel","version":8},"target":{"objectKey":"demo.office.expense","version":3}}
                """);
        return archive.create(solution, "1.10.0", "差旅样板", List.of(trip, expense), List.of(rule), flows, directory);
    }

    private Map<String, byte[]> files() throws IOException {
        return files(export());
    }

    private Map<String, byte[]> files(byte[] bytes) throws IOException {
        var files = new LinkedHashMap<String, byte[]>();
        try (var stream = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for (var entry = stream.getNextEntry(); entry != null; entry = stream.getNextEntry()) {
                files.put(entry.getName(), stream.readAllBytes());
            }
        }
        return files;
    }

    private void rejected(Map<String, byte[]> files, String message) {
        assertThat(assertThrows(BizException.class, () -> archive.parse(zip(files))).getMsg()).contains(message);
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        var buffer = new ByteArrayOutputStream();
        try (var stream = new ZipOutputStream(buffer)) {
            for (var file : files.entrySet()) {
                stream.putNextEntry(new ZipEntry(file.getKey()));
                stream.write(file.getValue());
                stream.closeEntry();
            }
        }
        return buffer.toByteArray();
    }
}
