package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.service.SolutionMigrations.Origin;
import sm.domain.sys.development.appsolution.service.SolutionMigrations.Revision;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Manifest;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SolutionMigrationsTests {
    private static final String KEY = "demo.office.travel";
    private static final String BODY = """
            {"objectKey":"demo.office.travel","name":"出差申请"}
            """.strip();
    private static final String FIRST = SolutionArchive.hash("历史表单");
    private static final String SECOND = SolutionArchive.hash("调整出差类型");
    private static final String THIRD = SolutionArchive.hash(BODY);
    private static final Fill TYPE = new Fill("tripType", "CODE", "ONSITE", List.of());
    private static final Fill CITY = new Fill("city", "FIXED", "南昌", List.of());
    private static final BillDelivery.Snapshot BILL = new BillDelivery.Snapshot(KEY, "出差申请", 3, BODY, Map.of(), false, 2);
    private final JsonMapper json = JsonMapper.builder().build();
    private final SolutionArchive archive = new SolutionArchive(json);

    private SolutionPackage create(Map<String, List<Revision>> paths) {
        var entity = new AppSolutionEntity();
        entity.setNumber("travel");
        entity.setName("差旅管理");
        entity.setApplication("demo.office");
        entity.setLineage("572a534b-263a-4c55-beac-160dc7bb3701");
        return archive.parse(archive.create(entity, "2.0.0", "", List.of(BILL), List.of(), List.of(), null, List.of(), null, paths));
    }

    private SolutionPackage bundle(List<Fill> second, List<Fill> third) {
        return create(Map.of(KEY, List.of(new Revision(1, FIRST, List.of()), new Revision(2, SECOND, second), new Revision(3, THIRD, third))));
    }

    private static List<Fill> pending(Manifest manifest, Origin origin) {
        return SolutionMigrations.pending(manifest, manifest.members().getFirst(), origin);
    }

    @Test
    void archivesOnlyTheSourceDigestsAndDeclarationsAndNeverReplaysOnFirstInstall() {
        var delivery = mock(BillDelivery.class);
        String expense = "demo.office.expense";
        var other = new BillDelivery.Snapshot(expense, "差旅报销", 1, "报销表单", Map.of(), false, 2);
        var selected = Set.of(KEY, expense);
        doAnswer(invocation -> {
            BiConsumer<String, BillDelivery.Revision> visitor = invocation.getArgument(1);
            visitor.accept(expense, new BillDelivery.Revision(1, other.definition(), List.of()));
            visitor.accept(KEY, new BillDelivery.Revision(1, "历史表单", List.of()));
            visitor.accept(KEY, new BillDelivery.Revision(2, "调整出差类型", List.of(TYPE)));
            visitor.accept(KEY, new BillDelivery.Revision(3, BODY, List.of(CITY)));
            return null;
        }).when(delivery).visitHistory(eq(selected), any());
        var paths = SolutionMigrations.history(delivery, List.of(BILL, other));
        verify(delivery).visitHistory(eq(selected), any());
        assertThat(paths.get(expense)).containsExactly(new Revision(1, SolutionArchive.hash(other.definition()), List.of()));
        var manifest = create(Map.of(KEY, paths.get(KEY))).manifest();
        assertThat(manifest.formatVersion()).isEqualTo(5);
        assertThat(manifest.confirmationKey(manifest.members().getFirst())).isEqualTo(KEY);
        assertThat(json.writeValueAsString(manifest)).contains(FIRST, SECOND, THIRD).doesNotContain("历史表单", "调整出差类型");
        assertThat(pending(manifest, null)).isEmpty();
        assertThat(pending(manifest, new Origin(1, FIRST))).containsExactly(TYPE, CITY);
        assertThat(pending(manifest, new Origin(2, SECOND))).containsExactly(CITY);
        assertThat(pending(manifest, new Origin(3, THIRD))).isEmpty();
    }

    @Test
    void rejectsMissingReorderedAndSubstitutedHistoryEvenWhenFinalDefinitionMatches() {
        assertThatThrownBy(() -> create(Map.of())).isInstanceOf(BizException.class).hasMessageContaining("迁移路径");
        assertThatThrownBy(() -> create(Map.of(KEY, List.of(new Revision(1, FIRST, List.of()), new Revision(3, THIRD, List.of())))))
                .isInstanceOf(BizException.class).hasMessageContaining("连续升级路径");
        assertThatThrownBy(() -> create(Map.of(KEY, List.of(new Revision(2, SECOND, List.of()), new Revision(1, FIRST, List.of()), new Revision(3, THIRD, List.of())))))
                .isInstanceOf(BizException.class).hasMessageContaining("不连续");
        var manifest = bundle(List.of(TYPE), List.of(CITY)).manifest();
        assertThatThrownBy(() -> pending(manifest, new Origin(2, FIRST))).isInstanceOf(BizException.class).hasMessageContaining("定义摘要不一致");
        assertThatThrownBy(() -> pending(manifest, new Origin(4, THIRD))).isInstanceOf(BizException.class).hasMessageContaining("版本倒退");
    }

    @Test
    void upgradesLegacyReceiptsBySourceVersionButCannotDiscardAnEstablishedPath() {
        var manifest = bundle(List.of(TYPE), List.of(CITY)).manifest();
        assertThat(pending(manifest, new Origin(2, null))).containsExactly(CITY);
        var legacy = new Manifest(1, manifest.number(), manifest.lineage(), manifest.name(), manifest.application(),
                manifest.release(), "", manifest.members(), null, null);
        legacy.verify();
        assertThat(pending(legacy, null)).isEmpty();
        assertThat(pending(legacy, new Origin(3, null))).isEmpty();
        assertThat(pending(legacy, new Origin(2, null))).isEmpty();
        assertThatThrownBy(() -> pending(legacy, new Origin(1, null)))
                .isInstanceOf(BizException.class).hasMessageContaining("逐版升级");
        assertThatThrownBy(() -> pending(legacy, new Origin(2, SECOND)))
                .isInstanceOf(BizException.class).hasMessageContaining("升级路径");
    }

    @Test
    void rejectsChangedWireTypesAndUnknownOrDuplicateDeclarationsBeforePlanning() {
        var paths = json.readTree("""
                {"demo.office.travel":[{"version":1,"digest":"sample","fills":[{"fieldId":"tripType","mode":"CODE","value":1001,"sources":[]}]}]}
                """);
        assertThatThrownBy(() -> SolutionMigrations.verifyTypes(paths)).isInstanceOf(BizException.class).hasMessageContaining("文本参数");
        var missingSources = json.readTree("""
                {"demo.office.travel":[{"version":2,"digest":"sample","fills":[{"fieldId":"tripType","mode":"CODE","value":"VISIT","sources":null}]}]}
                """);
        assertThatThrownBy(() -> SolutionMigrations.verifyTypes(missingSources)).isInstanceOf(BizException.class).hasMessageContaining("文本参数");
        assertThatThrownBy(() -> bundle(List.of(TYPE, TYPE), List.of())).isInstanceOf(BizException.class).hasMessageContaining("重复");
        var script = new Fill("city", "SCRIPT", "arbitrary", List.of());
        assertThatThrownBy(() -> bundle(List.of(script), List.of())).isInstanceOf(BizException.class).hasMessageContaining("回填声明无效");
        assertThatThrownBy(() -> create(Map.of(KEY, List.of(new Revision(1, FIRST, List.of()), new Revision(2, SECOND, List.of()), new Revision(3, SECOND, List.of())))))
                .isInstanceOf(BizException.class).hasMessageContaining("末版");
    }

    @Test
    void onlyIndependentDeclarationsCanBeMergedAcrossVersions() {
        var origin = new Origin(1, FIRST);
        assertThat(pending(bundle(List.of(TYPE), List.of(TYPE)).manifest(), origin)).containsExactly(TYPE);
        var changed = new Fill("tripType", "CODE", "REMOTE", List.of());
        var dependent = new Fill("choice", "FIELD", null, List.of("tripType"));
        assertThatThrownBy(() -> pending(bundle(List.of(TYPE), List.of(changed)).manifest(), origin))
                .isInstanceOf(BizException.class).hasMessageContaining("分步升级");
        assertThatThrownBy(() -> pending(bundle(List.of(TYPE), List.of(dependent)).manifest(), origin))
                .isInstanceOf(BizException.class).hasMessageContaining("中间版本");
        assertThat(pending(bundle(List.of(TYPE), List.of(dependent)).manifest(), new Origin(2, SECOND))).containsExactly(dependent);
        var formula = new Fill("duration", "FORMULA", "custom.duration", List.of("start", "end"), FIRST);
        var edited = new Fill("duration", "FORMULA", "custom.duration", List.of("start", "end"), SECOND);
        assertThatThrownBy(() -> pending(bundle(List.of(formula), List.of(edited)).manifest(), origin))
                .isInstanceOf(BizException.class).hasMessageContaining("分步升级");
    }

    @Test
    void planningReusesTheSourceVersionAndInvalidatesPriorEvidenceWithoutPersistingSamples() {
        var bundle = bundle(List.of(TYPE), List.of(CITY));
        var bills = mock(BillDelivery.class);
        var ledger = mock(SolutionLedger.class);
        var planner = new SolutionPlanner(bills, mock(ConversionDelivery.class), ledger, mock(SolutionWorkflows.class), json,
                mock(CurrentUserContext.class), mock(DirectoryInstallation.class), mock(ReportDelivery.class), mock(PrintDelivery.class));
        // 来源 V2 首装为本地 V1。升级只应用来源 V3 的声明，落地版本仍由本地发布器决定。
        when(ledger.installed("travel")).thenReturn(new SolutionLedger.Installed(bundle.manifest().lineage(), "demo.office",
                "1.0.0", "previous", 0, Map.of(KEY, new Origin(2, SECOND))));
        var baseline = new SolutionLedger.Baseline("BILL", KEY, 1, SolutionArchive.hash("{}"));
        when(ledger.verifyOwnership(bundle.manifest())).thenReturn(Map.of(baseline.identity(), baseline));
        when(bills.plan(KEY, BODY, Map.of(), null, List.of(CITY))).thenReturn(plan("first"), plan("second"));
        var first = planner.plan(bundle).view();
        var second = planner.plan(bundle).view();
        assertThat(first.issues()).isEmpty();
        assertThat(second.issues()).isEmpty();
        assertThat(first.planId()).isNotBlank().isNotEqualTo(second.planId());
        assertThat(first.items()).singleElement().satisfies(item -> {
            assertThat(item.sourceVersion()).isEqualTo(3);
            assertThat(item.sourceDigest()).isEqualTo(THIRD);
            assertThat(item.version()).isEqualTo(2);
            assertThat(item.evolution().steps().getFirst().samples()).isEmpty();
            assertThat(item.evolution().fills().getFirst().value()).isNull();
        });
    }

    private BillDelivery.Plan plan(String fingerprint) {
        var descriptor = new BillDescriptor(KEY, "出差申请", 2, "METADATA", List.of(), List.of(), List.of());
        var change = new BillEvolution.Step("header", "city", "城市", "city", "t_demo_travel", "city", "BACKFILL", null, null,
                "补齐城市", 1, 1, List.of("样例单号"));
        var evolution = new BillEvolution(List.of(change), List.of(CITY), fingerprint, List.of(), List.of());
        return new BillDelivery.Plan(descriptor, BODY, "{}", 1, List.of(), List.of(), List.of(), Map.of(), List.of(), false, evolution);
    }
}
