package sm.domain.sys.base.org.service;

import java.time.LocalDateTime;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.entity.OrgEntity;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.model.form.OrgStatusForm;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class OrgTxService {
    private final OrgMapper mapper;
    private final OrgChangePolicy policy;
    private final UserAssignmentReader userAssignmentReader;

    public Long save(OrgSaveForm form) {
        var plan = policy.structure(form, true);
        OrgEntity current = plan.current();
        OrgEntity entity = current == null ? new OrgEntity() : current;
        boolean refreshPaths = current != null && (!Objects.equals(current.getNumberPath(), plan.numberPath())
                || !Objects.equals(current.getNamePath(), plan.namePath()));
        entity.setNumber(form.getNumber());
        entity.setName(form.getName());
        entity.setParentId(form.getParentId());
        entity.setOrgType(form.getOrgType());
        entity.setSort(form.getSort() == null ? 99 : form.getSort());
        String description = form.getDescription();
        entity.setDescription(description == null || description.isBlank() ? null : description.trim());
        entity.setNumberPath(plan.numberPath());
        entity.setNamePath(plan.namePath());
        if (current == null) {
            entity.setEnabled(true);
            entity.setArchived(false);
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增组织失败");
            }
        } else if (mapper.updateById(entity) != 1) {
            throw OrgChangePolicy.conflict();
        }
        if (refreshPaths && !mapper.refreshDescendantPaths(entity)) {
            throw OrgChangePolicy.conflict();
        }
        return entity.getId();
    }

    public void changeStatus(OrgStatusForm form, OrgStatusAction action) {
        var targets = policy.targets(form, action, true);
        boolean enabledPrimary = (action == OrgStatusAction.DISABLE || action == OrgStatusAction.ARCHIVE)
                && userAssignmentReader.hasEnabledPrimaryAssignments(targets.ids());
        var blockers = policy.blockers(targets, action, enabledPrimary);
        if (!blockers.isEmpty()) {
            throw new BizException(enabledPrimary ? ResultEnum.BILL_STATUS_ERROR : ResultEnum.PARAM_ERROR, blockers.getFirst());
        }

        LocalDateTime archivedAt = LocalDateTime.now();
        for (OrgEntity organization : targets.organizations()) {
            boolean enable = action == OrgStatusAction.ENABLE;
            if (action == OrgStatusAction.ARCHIVE || action == OrgStatusAction.UNARCHIVE) {
                // 解封只恢复行政组织身份，必须另行启用才允许新增任职。
                boolean archive = action == OrgStatusAction.ARCHIVE;
                organization.setArchived(archive);
                organization.setArchivedAt(archive ? archivedAt : null);
            } else if (Objects.equals(organization.getEnabled(), enable)) {
                continue;
            }
            organization.setEnabled(enable);
            if (mapper.updateById(organization) != 1) {
                throw OrgChangePolicy.conflict();
            }
        }
    }
}
