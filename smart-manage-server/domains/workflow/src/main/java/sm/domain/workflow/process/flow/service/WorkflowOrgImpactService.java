package sm.domain.workflow.process.flow.service;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgImpactContributor;
import sm.domain.sys.base.org.contract.OrgReferenceCount;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.InstanceMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;

/** 工作流装配时才提供影响统计。只统计方案直接指定的组织和在途实例的归属组织。 */
@Service
@RequiredArgsConstructor
public class WorkflowOrgImpactService implements OrgImpactContributor {
    private final BindingMapper bindings;
    private final InstanceMapper instances;

    @Override
    public List<OrgReferenceCount> countReferences(Collection<Long> orgIds) {
        if (orgIds.isEmpty()) {
            return List.of();
        }
        var counts = new java.util.ArrayList<OrgReferenceCount>();
        long enabled = bindings.selectCount(new LambdaQueryWrapper<BindingEntity>()
                .eq(BindingEntity::getEnabled, true)
                .in(BindingEntity::getOrgId, orgIds));
        if (enabled > 0) {
            counts.add(new OrgReferenceCount("启用的审批方案", enabled));
        }
        long active = instances.selectCount(new LambdaQueryWrapper<InstanceEntity>()
                .in(InstanceEntity::getOrgId, orgIds)
                .in(InstanceEntity::getStatus, "RUNNING", "SUSPENDED"));
        if (active > 0) {
            counts.add(new OrgReferenceCount("在途审批实例", active));
        }
        return counts;
    }
}
