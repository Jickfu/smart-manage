package sm.domain.demo.office;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.stp.StpUtil;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.node.ObjectNode;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPublishForm;
import sm.domain.sys.development.appsolution.model.form.SolutionSaveForm;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.appsolution.service.SolutionInstallService;
import sm.domain.sys.development.billdesign.constant.BillDesignPermission;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mockStatic;

/** 来源和目标分别回滚，跨环境只传递实际发布的方案包。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelEvolutionPostgresTests extends TravelSolutionFixture {
    private static final LocalDate DAY = LocalDate.of(2030, 5, 1);
    private static final String TYPE = "travelHead_tripType";
    private static final long VISIT = 541100000000000011L;
    private static final long MEETING = 541100000000000012L;
    private static final long LOCAL_MEETING = 541100000000000112L;

    private record Packages(String first, String upgrade) {
    }

    private Packages sourcePackages() throws IOException {
        var examples = Path.of("docs", "office");
        var travel = Files.readString(examples.resolve("travel.bill.json"));
        var expense = Files.readString(examples.resolve("expense.bill.json"));
        var rule = Files.readString(examples.resolve("travel-expense.conversion.json"));
        var service = context.getBean(AppSolutionService.class);
        return database.transaction.execute(status -> {
            status.setRollbackOnly();
            publishDesign(travel, false);
            publishDesign(expense, false);
            publishConversion(rule, null);
            var saved = service.save(new SolutionSaveForm(null, null, "travel_evolution", "差旅管理", "demo.office",
                    List.of(SOURCE, TARGET), List.of("createExpense"), List.of()));
            var first = service.publish(new SolutionPublishForm(saved.id(), saved.version(), "1.0.0", "", Map.of(SOURCE, 1, TARGET, 1, "createExpense", 1)));
            long missing = draft(null);
            long submitted = submitTravel(DAY);
            int oldVersion = version(missing);
            int submittedVersion = version(submitted);

            // 回填只属于 V2，V3 只扩大文本长度，不再次声明填数。
            var fill = new Fill(TYPE, "CODE", "MEETING", List.of());
            var batch = publishTravelBatch(nextDesign(List.of(fill)));
            var source = batch.steps().stream().filter(item -> SOURCE.equals(item.key())).findFirst().orElseThrow();
            assertRedactedFill(source.evolution());
            assertThat(tripType(missing)).isEqualTo(MEETING);
            assertThat(version(missing)).isEqualTo(oldVersion + 1);
            assertThat(tripType(submitted)).isEqualTo(VISIT);
            assertThat(version(submitted)).isEqualTo(submittedVersion);
            publishTravelBatch(nextDesign(List.of()));
            service.publish(new SolutionPublishForm(saved.id(), first.version(), "1.1.0", "", Map.of(SOURCE, 3, TARGET, 1, "createExpense", 3)));
            return new Packages(download(saved.id(), "1.0.0"), download(saved.id(), "1.1.0"));
        });
    }

    private String download(long id, String release) {
        var archive = context.getBean(AppSolutionService.class).download(new SolutionDownloadForm(id, release));
        return Base64.getEncoder().encodeToString(archive.content());
    }

    private BillDesignForm nextDesign(List<Fill> fills) {
        var current = context.getBean(BillDesignService.class).detail(new BillDesignForm(SOURCE, null, null));
        var model = json.valueToTree(current.definition());
        for (var field : model.at("/entities/0/fields")) {
            if (TYPE.equals(field.path("id").asString())) {
                ((ObjectNode) field).put("required", true);
            }
            if (fills.isEmpty() && "destination".equals(field.path("key").asString())) {
                ((ObjectNode) field).put("maxLength", 150);
            }
        }
        return new BillDesignForm(SOURCE, current.version(), json.treeToValue(model, BillDefinitionForm.class), null, fills, null, null);
    }

    private long draft(Long tripType) {
        var draft = travelDraft(DAY, Map.of());
        var fields = new LinkedHashMap<>(draft.values());
        fields.put("tripType", tripType == null ? null : tripType.toString());
        var lines = draft.entries().get("costs").stream().map(values -> new BillSaveForm.Row(null, values)).toList();
        var command = new BillSaveForm(SOURCE, 1, 1L, null, null, DAY, fields, Map.of("costs", lines), UUID.randomUUID());
        return Long.parseLong(context.getBean(BillRuntimeService.class).save(command));
    }

    private int version(long id) {
        return jdbc.queryForObject("SELECT version FROM t_demo_travel WHERE id=?", Integer.class, id);
    }

    private Long tripType(long id) {
        return jdbc.queryForObject("SELECT trip_type FROM t_demo_travel WHERE id=?", Long.class, id);
    }

    private SolutionInstallForm preview(String content) {
        var plan = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(content));
        assertThat(plan.issues()).isEmpty();
        return new SolutionInstallForm(content, plan.planId(), UUID.randomUUID().toString());
    }

    private static void assertRedactedFill(BillEvolution evolution) {
        assertThat(evolution.fills()).containsExactly(new Fill(TYPE, "CODE", null, List.of()));
        assertThat(evolution.steps()).filteredOn(step -> "BACKFILL".equals(step.kind())).singleElement().satisfies(step -> {
            assertThat(step.affected()).isOne();
            assertThat(step.passed()).isOne();
            assertThat(step.samples()).isEmpty();
        });
    }

    @Test
    void installingTheLatestSnapshotAndCopyingItNeverRequiresHistoricalBackfills() throws IOException {
        var packages = sourcePackages();
        var installer = context.getBean(SolutionInstallService.class);
        var service = context.getBean(ApplicationReleaseService.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            permissions.when(() -> StpUtil.checkPermission(BillDesignPermission.BACKFILL)).thenThrow(new SaTokenException("无回填权限"));
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                // 目标没有历史补值对应的有效资料，仍能建立最终空表和独立副本。
                jdbc.update("UPDATE t_sys_basic_data_item SET enabled=false WHERE id=?", MEETING);
                var installed = installer.install(preview(packages.upgrade()));
                assertThat(installed.status()).as(installed.message()).isEqualTo("SUCCESS");
                assertThat(installed.items()).filteredOn(item -> SOURCE.equals(item.key())).singleElement().satisfies(item -> {
                    assertThat(item.sourceVersion()).isEqualTo(3);
                    assertThat(item.version()).isOne();
                    assertThat(item.evolution().fills()).isEmpty();
                });
                String target = "demo.trip_copy";
                var saved = service.save(new ApplicationReleaseForm(null, null, "demo.office", Mode.COPY, target, "差旅副本",
                        copyTravelChoices("demo.office", target)));
                var checked = service.check(new ApplicationReleaseForm.Check(saved.id(), saved.version()));
                assertThat(checked.issues()).isEmpty();
                var copy = service.execute(new ApplicationReleaseForm.Execute(checked.id(), checked.version(), UUID.randomUUID().toString()));
                assertThat(copy.status()).as(copy.issues().toString()).isEqualTo(ApplicationReleaseVO.Status.SUCCESS);
                assertThat(copy.steps()).filteredOn(item -> (target + ".travel").equals(item.key())).singleElement().satisfies(item -> {
                    assertThat(item.version()).isOne();
                    assertThat(item.evolution().fills()).isEmpty();
                });
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_demo_travel_copy", Integer.class)).isZero();
            });
        }
    }

    @Test
    void upgradingAcrossTwoVersionsRechecksRowsAndResolvesTheLocalCodeExactlyOnce() throws IOException {
        var packages = sourcePackages();
        var installer = context.getBean(SolutionInstallService.class);
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            database.transaction.executeWithoutResult(status -> {
                status.setRollbackOnly();
                assertThat(jdbc.update("UPDATE t_sys_basic_data_item SET id=? WHERE id=?", LOCAL_MEETING, MEETING)).isOne();
                assertThat(installer.install(preview(packages.first())).status()).isEqualTo("SUCCESS");
                long first = draft(null);
                long second = draft(VISIT);
                var stale = preview(packages.upgrade());
                // 缺值行数仍为一，换了待补单据，原预检凭据必须失效。
                jdbc.update("UPDATE t_demo_travel SET trip_type=CASE WHEN id=? THEN ? ELSE NULL END WHERE id IN (?,?)", first, VISIT, first, second);
                int prior = version(second);
                var rejected = installer.install(stale);
                assertThat(rejected.status()).isEqualTo("FAILED");
                assertThat(rejected.message()).contains("未写入业务变更");
                assertThat(tripType(second)).isNull();

                var current = preview(packages.upgrade());
                assertThat(current.planId()).isNotEqualTo(stale.planId());
                // 预检之后收回执行权限，不能凭旧摘要补数或占用该请求号。
                permissions.when(() -> StpUtil.checkPermission(BillDesignPermission.BACKFILL)).thenThrow(new SaTokenException("无回填权限"));
                assertThatThrownBy(() -> installer.install(current)).isInstanceOf(SaTokenException.class);
                assertThat(tripType(second)).isNull();
                assertThat(jdbc.queryForObject("SELECT count(*) FROM t_sys_app_solution_run WHERE request_id=?", Integer.class, current.requestId())).isZero();
                permissions.reset();
                permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
                var result = installer.install(current);
                assertThat(result.status()).as(result.message()).isEqualTo("SUCCESS");
                assertThat(result.items()).filteredOn(item -> SOURCE.equals(item.key())).singleElement().satisfies(item -> {
                    assertThat(item.sourceVersion()).isEqualTo(3);
                    assertThat(item.version()).isEqualTo(2);
                    assertThat(item.changes()).anyMatch(change -> change.contains("V1 → V3"));
                    assertRedactedFill(item.evolution());
                });
                assertThat(tripType(first)).isEqualTo(VISIT);
                assertThat(tripType(second)).isEqualTo(LOCAL_MEETING);
                assertThat(jdbc.queryForObject("""
                        SELECT character_maximum_length FROM information_schema.columns
                        WHERE table_schema='public' AND table_name='t_demo_travel' AND column_name='destination'
                        """, Integer.class)).isEqualTo(150);
                assertThat(installer.install(current)).isEqualTo(result);
                assertThat(installer.install(preview(packages.upgrade())).status()).isEqualTo("UNCHANGED");
                assertThat(version(second)).isEqualTo(prior + 1);

                // 指针存在外键，但只有成功回执才能作为下次升级的来源基线。
                jdbc.update("UPDATE t_sys_app_solution_install SET request_id=? WHERE number='travel_evolution'", rejected.requestId());
                var corrupted = context.getBean(AppSolutionService.class).plan(new SolutionPlanForm(packages.upgrade()));
                assertThat(corrupted.issues()).anyMatch(issue -> issue.contains("成功回执"));
                assertThat(corrupted.planId()).isEmpty();
            });
        }
    }
}
