package sm.domain.sys.base.org.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgImpactContributor;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.model.form.OrgStatusForm;
import sm.domain.sys.base.org.model.vo.OrgImpactVO;
import sm.domain.sys.base.user.contract.AssignmentCounts;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 组织变更确认前的只读影响摘要，不在用户确认期间持锁，也不替代命令校验。 */
@Service
@RequiredArgsConstructor
public class OrgImpactService {
    private final OrgMapper mapper;
    private final OrgChangePolicy policy;
    private final UserAssignmentReader assignments;
    private final List<OrgImpactContributor> contributors;

    public OrgImpactVO previewSave(OrgSaveForm form) {
        if (form.getId() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "预览变更时组织ID不能为空");
        }
        var plan = policy.structure(form, false);
        var current = plan.current();
        var item = new OrgImpactVO.Item(current.getId(), current.getNamePath(), current.getNumberPath(),
                plan.namePath(), plan.numberPath(), plan.targetParentVersion());
        return assembleImpact(List.of(item), plan.changed(), plan.affectedIds().size() - 1, plan.affectedIds(),
                assignments.countAssignments(plan.affectedIds()), List.of());
    }

    public OrgImpactVO previewStatus(OrgStatusForm form, OrgStatusAction action) {
        var targets = policy.targets(form, action, false);
        var counts = assignments.countAssignments(targets.ids());
        var blockers = policy.blockers(targets, action, counts.enabledPrimaryUserCount() > 0);
        var items = targets.organizations().stream()
                .map(org -> new OrgImpactVO.Item(org.getId(), org.getNamePath(), org.getNumberPath(),
                        org.getNamePath(), org.getNumberPath(), null))
                .toList();
        // 状态不级联。未勾选的下级只计入提示，不把其任职或业务引用计入本次影响。
        int descendantCount = mapper.countSubtree(targets.ids()) - targets.ids().size();
        return assembleImpact(items, false, descendantCount, targets.ids(), counts, blockers);
    }

    private OrgImpactVO assembleImpact(List<OrgImpactVO.Item> items, boolean changed, int descendants,
            List<Long> ids, AssignmentCounts counts, List<String> blockers) {
        var references = contributors.stream()
                .flatMap(contributor -> contributor.countReferences(ids).stream()).toList();
        return new OrgImpactVO(items, changed, descendants, counts.primaryUserCount(), counts.enabledPrimaryUserCount(),
                counts.secondaryUserCount(), references, blockers);
    }
}
