package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Fill;
import sm.domain.sys.development.billdesign.contract.BillEvolution.Step;
import sm.domain.sys.development.billdesign.contract.BillPublicationGuard;
import sm.domain.sys.development.billdesign.service.BillDesignWriter.Publication;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 三个发布入口共用同一受限变更集。内部写集拥有业务值，只有概览可对外返回。 */
@Component
@RequiredArgsConstructor
class BillEvolutionPlanner {
    private final JdbcTemplate jdbc;
    private final BillBackfill backfill;
    private final BillObjectDefinitions definitions;
    private final List<BillPublicationGuard> guards;
    private final CurrentUserContext user;

    record Plan(BillEvolution summary, List<Step> structure, BillBackfill.Plan data) {
    }

    Plan prepare(Publication publication, List<Fill> requested, List<String> extra, List<String> impacts, boolean executing) {
        var old = publication.installed();
        var next = publication.next();
        var schema = new BillTableSchema(jdbc);
        if (executing) {
            schema.lock(old, next);
        }
        if (old != null && !old.equals(next)) {
            jdbc.execute("SET LOCAL statement_timeout='15s'");
        }
        var structure = schema.changes(old, next, guards);
        BillDataPolicies.checkExisting(jdbc, old, next);
        var fills = BillEvolution.normalize(requested);
        if (executing && (!fills.isEmpty() || structure.stream().anyMatch(step -> "REQUIRED".equals(step.kind())))) {
            // 基础资料行和层级在复核后不得失效，避免同码换行或并发停用。
            if (!fills.isEmpty() && next.entities().stream().flatMap(section -> section.fields().stream()).anyMatch(field -> "BASIC".equals(BillReferenceSource.target(field)))) {
                jdbc.execute("LOCK TABLE t_sys_basic_data_category,t_sys_basic_data_item IN SHARE MODE");
            }
        }
        // 候选已按新目录校验。协同预检读取的业务行仍属于当前版本，执行时则必须使用已正式生效的新目录。
        var inspection = !executing && !fills.isEmpty() ? definitions.forBackfill(next, publication.referenceSources()) : next;
        var data = backfill.inspect(old, inspection, structure, fills);
        var issues = Stream.of(publication.publicationIssues(), data.issues(), impacts).flatMap(List::stream).distinct().toList();
        List<Step> ordered = new ArrayList<>();
        structure.stream().filter(step -> !"REQUIRED".equals(step.kind())).forEach(ordered::add);
        ordered.addAll(data.steps());
        structure.stream().filter(step -> "REQUIRED".equals(step.kind())).forEach(ordered::add);
        var changes = Stream.concat(ordered.stream().map(Step::description), extra.stream()).toList();
        // 使用实际输入而非样例或总数。新装时应用 ID 尚未生成，不把本地生成值当作迁移身份。
        String fingerprint = BillEvidence.hash(publication.previousVersion(), publication.entity() == null ? null : publication.entity().getVersion(),
                old, next, publication.referenceSources(), user.getUserId(), fills.isEmpty() ? user.getOptionalOrgId() : user.getOrgId(), structure, fills, data.drafts().stream().map(BillBackfill.Draft::evidence).toList(), issues, changes);
        return new Plan(new BillEvolution(List.copyOf(ordered), fills, fingerprint, issues, changes), structure, data);
    }

    void execute(Publication publication, Plan plan) {
        var evolution = plan.summary();
        check(evolution.issues().isEmpty(), String.join("；", evolution.issues()));
        var schema = new BillTableSchema(jdbc);
        schema.prepareColumns(publication.next(), plan.structure());
        backfill.execute(publication.next(), plan.data());
        schema.finish(publication.next(), plan.structure());
    }
}
