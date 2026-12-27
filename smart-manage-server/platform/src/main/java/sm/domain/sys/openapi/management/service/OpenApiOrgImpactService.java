package sm.domain.sys.openapi.management.service;

import java.util.Collection;
import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgImpactContributor;
import sm.domain.sys.base.org.contract.OrgReferenceCount;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;

/** 按固定代理组织汇总启用的应用，不返回凭据或应用明细。 */
@Service
@RequiredArgsConstructor
public class OpenApiOrgImpactService implements OrgImpactContributor {
    private final OpenApiApplicationMapper applications;

    @Override
    public List<OrgReferenceCount> countReferences(Collection<Long> orgIds) {
        if (orgIds.isEmpty()) {
            return List.of();
        }
        long count = applications.selectCount(new LambdaQueryWrapper<OpenApiApplicationEntity>()
                .eq(OpenApiApplicationEntity::getEnabled, true)
                .in(OpenApiApplicationEntity::getProxyOrgId, orgIds));
        return count > 0 ? List.of(new OrgReferenceCount("启用的开放平台应用", count)) : List.of();
    }
}
