package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.List;

import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO.Conflict;
import sm.domain.sys.development.appsolution.service.SolutionLedger.Baseline;
import sm.domain.sys.development.appsolution.service.SolutionPackage.Member;
import sm.domain.sys.development.common.DraftConflict;
import sm.system.exception.BizException;

/** 保留原有阻断清单，给能取得稳定身份的资源同时提供定位信息，不传递草稿正文或业务数据。 */
final class SolutionDiagnostics {
    final List<String> issues;
    final List<Conflict> conflicts = new ArrayList<>();

    SolutionDiagnostics() {
        this(new ArrayList<>());
    }

    SolutionDiagnostics(List<String> issues) {
        this.issues = issues;
    }

    void failure(Member member, Baseline expected, String prefix, BizException failure) {
        String reason = prefix + member.key() + " · " + failure.getMsg();
        if (failure instanceof DraftConflict draft) {
            if (expected == null) {
                member(member, "OWNERSHIP", draft.publishedVersion(), reason);
            } else if (draft.publishedVersion() != expected.version()) {
                member(member, "BASELINE", draft.publishedVersion(), reason + "，本地发布版本偏离上次落地 V" + expected.version());
            } else {
                member(member, "DRAFT", draft.publishedVersion(), reason);
            }
        } else {
            member(member, "RESOURCE", null, reason);
        }
    }

    void member(Member item, String code, Integer localVersion, String reason) {
        issues.add(reason);
        conflicts.add(new Conflict(code, item.kind(), item.key(), item.version(), localVersion, reason));
    }

    void external(String kind, List<String> keys, String reason) {
        issues.add(reason);
        for (String key : keys) {
            conflicts.add(new Conflict("DEPENDENCY", kind, key, null, null, reason));
        }
    }
}
