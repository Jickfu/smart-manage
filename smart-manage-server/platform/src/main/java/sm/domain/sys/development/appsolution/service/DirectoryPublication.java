package sm.domain.sys.development.appsolution.service;

import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryVO;
import sm.system.exception.BizException;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 发布只读取已经应用的运行目录，未应用编排不会进入 ZIP。 */
@Component
@RequiredArgsConstructor
class DirectoryPublication {
    private final DirectoryCatalog catalog;
    private final DirectoryLedger ledger;
    private final SolutionLedger solutions;
    private final SolutionArchive archive;
    private final JsonMapper json;

    SolutionDirectoryVO preview(AppSolutionEntity entity, List<String> bills) {
        var owner = ledger.owner(entity.getApplication());
        boolean owned = entity.getLineage().equals(owner);
        try {
            check(owner == null || owned, "应用目录已经由其他方案管理，仅可发布资源");
            var directory = read(entity, bills, false, owned);
            var entries = directory.menus().stream().map(item -> new SolutionDirectoryVO.Entry(
                    item.name(), item.number(), item.parent(), item.objectKey(), item.permission(), item.enabled())).toList();
            return new SolutionDirectoryVO(owned, digest(directory), directory.application().name(), entries, null);
        } catch (BizException exception) {
            return new SolutionDirectoryVO(owned, null, null, List.of(), exception.getMsg());
        }
    }

    SolutionDirectory freeze(AppSolutionEntity entity, List<String> bills, String confirmation) {
        boolean owned = entity.getLineage().equals(ledger.owner(entity.getApplication()));
        if (confirmation == null) {
            check(!owned, "后续版本必须保留受管应用目录");
            return null;
        }
        var directory = read(entity, bills, true, owned);
        check(confirmation.equals(digest(directory)), "应用目录已变化，请刷新后重新核对");
        ledger.claim(entity.getApplication(), entity.getLineage());
        return directory;
    }

    private SolutionDirectory read(AppSolutionEntity entity, List<String> bills, boolean lock, boolean owned) {
        var target = catalog.target(entity.getApplication(), lock);
        check(target.lineage() == null, "不能将已安装的应用目录作为其他方案的来源");
        SolutionDirectory prior = owned ? archive.parse(solutions.download(entity.getId(), entity.getLatest()).content()).manifest().directory() : null;
        check(!owned || prior != null, "目录来源基线缺失");
        Set<String> previous = prior == null ? Set.of() : prior.byNumber().keySet();
        var directory = catalog.export(target, lock, previous, Set.copyOf(bills));
        directory.verify(entity.getApplication(), bills);
        if (prior != null) {
            var entries = directory.byNumber();
            for (var menu : prior.menus()) {
                var candidate = entries.get(menu.number());
                check(candidate != null && menu.sameBinding(candidate), "不能移除或改绑已发布的菜单，请保留入口并停用：" + menu.number());
            }
        }
        return directory;
    }

    private String digest(SolutionDirectory directory) {
        return SolutionArchive.hash(json.writeValueAsBytes(directory));
    }
}
