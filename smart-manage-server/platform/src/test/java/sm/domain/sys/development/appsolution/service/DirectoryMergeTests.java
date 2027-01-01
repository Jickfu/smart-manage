package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO.Change;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Application;
import sm.domain.sys.development.appsolution.service.SolutionDirectory.Menu;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DirectoryMergeTests {
    private static final Application APP = new Application("office", "办公样板", "app", "#165dff", 1, null);
    private final List<Change> changes = new ArrayList<>();
    private final List<String> issues = new ArrayList<>();
    private final DirectoryMerge merge = new DirectoryMerge(changes, issues);

    private static SolutionDirectory directory(String name, String parent, boolean enabled) {
        return new SolutionDirectory(APP, List.of(new Menu("travel", name, parent, "demo.office.travel",
                "demo:office:travel:listPage", null, null, 10, enabled)));
    }

    @Test
    void keepsLocalOverridesThroughConsecutiveUpgradesAndAcceptsIndependentParentChanges() {
        var source = directory("申请", null, true);
        var current = directory("我的申请", null, false);
        var incoming = directory("出差申请", "trips", true);
        var first = merge.merge(source, source, current, incoming);
        assertThat(first).isEqualTo(directory("我的申请", "trips", false));
        assertThat(changes).extracting(Change::decision).contains("更新", "保留现场");
        var next = merge.merge(incoming, first, first, directory("新版申请", "business", true));
        assertThat(next).isEqualTo(directory("我的申请", "business", false));
        assertThat(issues).isEmpty();
    }

    @Test
    void rejectsGroupPermissionsReservedForTheIncomingObject() {
        var entry = directory("出差申请", "trips", true).menus().getFirst();
        var group = new Menu("trips", "差旅", null, null, "demo:office:travel:save", null, null, 0, true);
        var incoming = new SolutionDirectory(APP, List.of(group, entry));
        var failure = assertThrows(BizException.class, () -> incoming.verify("demo.office", new SolutionChecks.Selection(List.of("demo.office.travel"), List.of(), List.of())));
        assertThat(failure.getMsg()).contains("权限前缀");
    }

    @Test
    void reportsCompetingMovesWithoutRebindingOrDroppingMenus() {
        var base = directory("申请", null, true);
        var local = directory("申请", "trips", true);
        var proposed = directory("申请", "financial", true);
        merge.merge(base, base, local, proposed);
        assertThat(issues).singleElement().asString().contains("上级分组");
        assertThat(changes).singleElement().satisfies(change -> {
            assertThat(change.decision()).isEqualTo("归属冲突");
            assertThat(change.current()).isEqualTo("trips");
        });
        assertThrows(BizException.class, () -> merge.merge(base, base, local, new SolutionDirectory(APP, List.of())));
        assertThrows(BizException.class, () -> merge.merge(base, base, local, new SolutionDirectory(APP,
                List.of(new Menu("travel", "报销", null, "demo.office.expense", "demo:office:expense:listPage", null, null, 10, true)))));
    }
}
