package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appworkspace.model.vo.WorkspaceComparisonVO.Change;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceResourceVO;
import sm.domain.sys.development.appworkspace.service.WorkspaceSnapshots.Document;
import sm.domain.sys.development.common.PluginActivity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkspaceInsightTests {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void stableIdentifiersDistinguishRenameFromOrderAndControlMovement() {
        var base = json.readTree("""
            {"plugins":[{"id":"save","key":"trimText"},{"id":"submit","key":"trimText"}],
             "layout":{"id":"page","children":[{"id":"first","children":[{"id":"city","name":"城市"}]},{"id":"second","children":[]}]}}
            """);
        var next = json.readTree("""
            {"layout":{"children":[{"id":"first","children":[]},{"id":"second","children":[{"name":"目的城市","id":"city"}]}],"id":"page"},
             "plugins":[{"id":"submit","key":"trimText"},{"id":"save","key":"trimText"}]}
            """);
        var changes = WorkspaceDifference.compare(base, next);
        assertEquals(3, changes.size());
        assertEquals(2, changes.stream().filter(item -> item.type().equals("移动")).count());
        assertEquals(List.of("layout/控件[city]/name"), changes.stream().filter(item -> item.type().equals("修改")).map(Change::path).toList());
        assertTrue(WorkspaceDifference.compare(base, base).isEmpty());
    }

    @Test
    void switchingBetweenMenuGroupAndRootIsAMoveInBothDirections() {
        var root = json.readTree("""
            {"directory":{"menus":[{"number":"travel","parent":null}]}}
            """);
        var grouped = json.readTree("""
            {"directory":{"menus":[{"number":"travel","parent":"office"}]}}
            """);
        for (var changes : List.of(WorkspaceDifference.compare(root, grouped), WorkspaceDifference.compare(grouped, root))) {
            assertEquals(1, changes.size());
            assertEquals("移动", changes.getFirst().type());
            assertEquals("directory/menus/[travel]/parent", changes.getFirst().path());
        }
    }

    @Test
    void solutionKeysIncludeMemberTypeAndPreserveMeaningfulMenuChanges() {
        var first = json.readTree("""
            {"members":[{"kind":"FLOW","key":"travel","version":1},{"kind":"RULE","key":"travel","version":2}],
             "directory":{"menus":[{"number":"travel","parent":"demo"}]}}
            """);
        var second = json.readTree("""
            {"members":[{"kind":"RULE","key":"travel","version":2},{"kind":"FLOW","key":"travel","version":2}],
             "directory":{"menus":[{"number":"travel","parent":"office"}]}}
            """);
        var changes = WorkspaceDifference.compare(first, second);
        assertEquals(List.of("members/[FLOW:travel]/version", "directory/menus/[travel]/parent"), changes.stream().map(Change::path).toList());
        assertEquals("移动", changes.getLast().type());
        var solution = document("SOLUTION", "demoTravel", first.toString());
        var draft = new Document(solution.resource(), WorkspaceSnapshots.DRAFT, json.readTree("""
            {"members":[{"kind":"FLOW","key":"travel","version":1},{"kind":"RULE","key":"travel"}]}
            """));
        assertTrue(WorkspaceDifference.compare(solution, draft).isEmpty());
        assertTrue(WorkspaceDifference.compare(draft, solution).isEmpty());
        assertTrue(solution.body().has("directory"));
    }

    @Test
    void comparesAutomaticallyIncludedHomeOnlyAcrossReleases() {
        var solution = document("SOLUTION", "expenseAnalysis", """
            {"members":[{"kind":"REPORT","key":"demo.office.analysis","version":2},{"kind":"HOME","key":"demo.office","version":1}]}
            """);
        var draft = new Document(solution.resource(), WorkspaceSnapshots.DRAFT, json.readTree("""
            {"members":[{"kind":"REPORT","key":"demo.office.analysis"}]}
            """));
        assertTrue(WorkspaceDifference.compare(solution, draft).isEmpty());
        var changed = new Document(solution.resource(), "2", json.readTree("""
            {"members":[{"kind":"REPORT","key":"demo.office.analysis","version":2},{"kind":"HOME","key":"demo.office","version":2}]}
            """));
        assertEquals(List.of("members/[HOME:demo.office]/version"), WorkspaceDifference.compare(solution, changed).stream().map(Change::path).toList());
        var report = document("REPORT", "demo.office.analysis", """
            {"objectKey":"demo.office.expense","sourceVersion":1}
            """);
        var relations = new WorkspaceImpact(List.of(report, solution)).inspect(solution);
        assertEquals(1, relations.size());
        assertEquals("demo.office.analysis", relations.getFirst().resource().number());
    }

    @Test
    void distinguishesBrokenLookupFromTransitiveImpactAndStopsAtCycles() {
        var project = document("BILL", "demo.office.travel_project", """
            {"masterData":{"lookupFields":[]},"entities":[{"fields":[{"id":"projectLimit","type":"DECIMAL"}]}]}
            """);
        var travel = document("BILL", "demo.office.travel", """
            {"entities":[{"fields":[{"id":"project","name":"项目","objectRef":{"objectKey":"demo.office.travel_project","version":1,"properties":[{"id":"field:projectLimit","type":"DECIMAL"}]}},
              {"id":"amount","name":"申请时上限","rules":{"defaultFieldId":"project","referenceProperty":"field:projectLimit"}}]}]}
            """);
        var rule = document("RULE", "createExpense", """
            {"source":{"objectKey":"demo.office.travel","version":1},"target":{"objectKey":"demo.office.expense","version":1}}
            """);
        var flow = document("FLOW", "approval", """
            {"objectKey":"demo.office.travel","nodes":[{"id":"node","type":"service","name":"下推","service":"demo.office.travel:createExpense","serviceRevision":"5"}]}
            """);
        var graph = new WorkspaceImpact(List.of(project, travel, rule, flow));
        var paths = graph.inspect(project);
        assertEquals(4, paths.size());
        assertEquals(List.of("demo.office.travel_project", "demo.office.travel", "createExpense", "approval"), paths.getLast().path());
        assertEquals("阻断", paths.getFirst().severity());
        assertTrue(paths.getFirst().location().contains("申请时上限"));
        assertTrue(paths.getFirst().reason().contains("field:projectLimit"));
        assertEquals("复核", paths.getLast().severity());
        assertEquals("5", graph.inspect(flow).getLast().requiredVersion());
        assertNull(graph.inspect(rule).get(1).resource());
        var prior = new Document(flow.resource(), "1", flow.body(), true);
        var latest = new Document(flow.resource(), "2", json.readTree("""
            {"objectKey":"demo.office.travel","nodes":[]}
            """));
        var solution = document("SOLUTION", "office", """
            {"members":[{"kind":"FLOW","key":"approval","version":2}]}
            """);
        var retained = new WorkspaceImpact(List.of(rule, latest, prior, solution));
        assertTrue(retained.inspect(rule).stream().anyMatch(item -> item.reverse()
                && "1".equals(item.version()) && item.location().contains("历史审批版本")));
        assertFalse(retained.inspect(rule).stream().anyMatch(item -> item.path().contains("office")));
        assertEquals("2", retained.inspect(solution).getFirst().version());
        var circular = document("BILL", "demo.office.travel_project", """
            {"entities":[{"fields":[{"id":"back","objectRef":{"objectKey":"demo.office.travel","version":1}}]}]}
            """);
        assertEquals(2, new WorkspaceImpact(List.of(circular, travel)).inspect(circular).size());
    }

    @Test
    void workflowImpactKeepsThePublishedBusinessRevisionInBothDirections() {
        var first = document("BILL", "demo.office.travel", "{}");
        var current = new Document(first.resource(), "2", first.body());
        var flow = document("FLOW", "approval", """
            {"objectKey":"demo.office.travel","businessRevision":"1","nodes":[]}
            """);
        var graph = new WorkspaceImpact(List.of(current, flow));
        var dependency = graph.inspect(flow).getFirst();
        assertEquals("2", dependency.version());
        assertEquals("1", dependency.requiredVersion());
        assertEquals("复核", dependency.severity());
        var affected = graph.inspect(current).getFirst();
        assertTrue(affected.reverse());
        assertEquals("1", affected.requiredVersion());
        assertEquals("复核", affected.severity());
        assertEquals("提示", graph.inspect(first).getFirst().severity());
        var draft = document("FLOW", "approval", """
            {"objectKey":"demo.office.travel","nodes":[]}
            """);
        assertNull(graph.inspect(draft).getFirst().requiredVersion());
    }

    @Test
    void freezeOnlyRevisionsAreComparedBetweenReleasesButNotReportedAsRemovedFromADraft() {
        var release = document("FLOW", "approval", """
            {"businessRevision":"1","nodes":[{"id":"push","service":"travel:push","serviceRevision":"2"}]}
            """);
        var draft = new Document(release.resource(), WorkspaceSnapshots.DRAFT, json.readTree("""
            {"nodes":[{"id":"push","service":"travel:push"}]}
            """));
        assertTrue(WorkspaceDifference.compare(release, draft).isEmpty());
        assertTrue(WorkspaceDifference.compare(draft, release).isEmpty());
        var newer = new Document(release.resource(), "2", json.readTree("""
            {"businessRevision":"3","nodes":[{"id":"push","service":"travel:push","serviceRevision":"4"}]}
            """));
        assertEquals(List.of("businessRevision", "nodes/[push]/serviceRevision"),
                WorkspaceDifference.compare(release, newer).stream().map(Change::path).toList());
    }

    @Test
    void latestObservationIsBoundedAndNeverReusedAcrossHostVersions() {
        var observations = new PluginActivity();
        var host = new PluginActivity.Host("demo.office.travel", 2);
        observations.record(host, "saveTrim", 10_500, true);
        observations.record(host, "submitTrim", 31_999, false);
        assertFalse(observations.recent(host, "submitTrim").success());
        assertEquals(31, observations.recent(host, "submitTrim").micros());
        assertNull(observations.recent(new PluginActivity.Host(host.key(), 1), "saveTrim"));
        for (int index = 0; index < 1023; index++) {
            observations.record(host, "other" + index, 0, true);
        }
        assertNull(observations.recent(host, "saveTrim"));
        assertFalse(observations.recent(host, "submitTrim").success());
    }

    private Document document(String kind, String key, String content) {
        var row = new WorkspaceResourceVO("demo.office", kind, "1", key, key, null, "PUBLISHED", "1", null, null, null, null, null, null, null, null);
        return new Document(row, "1", json.readTree(content));
    }
}
