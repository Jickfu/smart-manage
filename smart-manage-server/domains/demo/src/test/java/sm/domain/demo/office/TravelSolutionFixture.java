package sm.domain.demo.office;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import cn.dev33.satoken.stp.StpUtil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Action;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Choice;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Kind;
import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm.Mode;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appsolution.service.ApplicationReleaseService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.infrastructure.persistence.FlywayMigrationConfig;
import sm.system.workflow.WorkflowSubmission;
import sm.test.BillConversionFixture;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

/** 标准差旅和带项目资料的样板共用申请人、实际明细和平台发布环境。 */
abstract class TravelSolutionFixture extends BillConversionFixture {
    static final String SOURCE = "demo.office.travel";
    static final String TARGET = "demo.office.expense";
    final WorkflowSubmission workflow = mock(WorkflowSubmission.class);

    @BeforeAll
    static void migrate() {
        var database = new PostgresWriteFixture().jdbc;
        assertThat(database.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        var platform = Flyway.configure().dataSource(database.getDataSource()).locations("classpath:db/platform/migration")
                .cleanDisabled(true).validateMigrationNaming(true).load();
        try (var migration = new AnnotationConfigApplicationContext(FlywayMigrationConfig.class)) {
            migration.getBean(FlywayMigrationStrategy.class).migrate(platform);
        }
    }

    @Override
    protected void registerProviders() {
        var users = mock(UserReferenceReader.class);
        when(users.requireEnabled(1L)).thenReturn(new UserReference(1L, "TEST", "原申请人", "applicant", null, true));
        var members = mock(OrganizationMemberReader.class);
        when(members.availableOrgIds(1L)).thenReturn(List.of(1L));
        context.registerBean(WorkflowSubmission.class, () -> workflow);
        context.registerBean(UserReferenceReader.class, () -> users);
        context.registerBean(OrganizationMemberReader.class, () -> members);
    }

    /** 使用实际的发布目录和计划重新绑定转换两端，避免旧规则在单据独立换版后失效。 */
    ApplicationReleaseVO publishTravelBatch(BillDesignForm draft) {
        try (var permissions = mockStatic(StpUtil.class)) {
            permissions.when(() -> StpUtil.hasPermission(anyString())).thenReturn(true);
            context.getBean(BillDesignService.class).save(draft);
            String app = draft.objectKey().substring(0, draft.objectKey().lastIndexOf('.'));
            var service = context.getBean(ApplicationReleaseService.class);
            var items = service.catalog(new ApplicationReleaseForm.Catalog(app, Mode.PUBLISH)).items().stream()
                    .map(item -> new Choice(item.kind(), item.key(), item.changed() ? Action.PUBLISH : Action.REBIND, item.key(), item.tables())).toList();
            var saved = service.save(new ApplicationReleaseForm(null, null, app, Mode.PUBLISH, app, "差旅协同发布", items));
            var checked = service.check(new ApplicationReleaseForm.Check(saved.id(), saved.version()));
            assertThat(checked.issues()).isEmpty();
            var result = service.execute(new ApplicationReleaseForm.Execute(checked.id(), checked.version(), UUID.randomUUID().toString()));
            assertThat(result.status()).as(result.issues().toString()).isEqualTo(ApplicationReleaseVO.Status.SUCCESS);
            return result;
        }
    }

    List<Choice> copyTravelChoices(String application, String copy) {
        var resources = context.getBean(ApplicationReleaseService.class).catalog(new ApplicationReleaseForm.Catalog(application, Mode.COPY)).items();
        return resources.stream().map(item -> {
            var tables = new LinkedHashMap<String, String>();
            item.tables().forEach((section, name) -> tables.put(section, name + "_copy"));
            String key = item.kind() == Kind.RULE ? "copyExpense" : item.key().replace(application, copy);
            return new Choice(item.kind(), item.key(), Action.COPY, key, tables);
        }).toList();
    }

    long submitTravel(LocalDate day) {
        return submitTravel(day, Map.of());
    }

    long submitTravel(LocalDate day, Map<String, Object> extra) {
        return submitTravel(SOURCE, day, extra);
    }

    long submitTravel(String objectKey, LocalDate day, Map<String, Object> extra) {
        return submit(objectKey, travelDraft(day, extra));
    }

    BillDraft travelDraft(LocalDate day, Map<String, Object> extra) {
        var head = new LinkedHashMap<String, Object>(Map.of("departure", "上海", "destination", "杭州", "reason", " 客户走访 ",
                "startDate", "2030-05-01", "endDate", "2030-05-02", "tripType", "541100000000000011", "companions", List.of()));
        head.put("department", null);
        head.put("returnDate", null);
        head.putAll(extra);
        return new BillDraft(1L, day, head, Map.of("costs", List.of(
                Map.of("item", "车费", "costItem", "541100000000000021", "amount", "123.45", "notes", "高铁"))));
    }
}
