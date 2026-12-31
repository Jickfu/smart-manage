package sm.domain.workflow.process.flow.service;

import java.util.Map;
import java.util.TreeMap;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.system.workflow.WorkflowReadiness;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 与适用方案切换共用业务锁。只检查绑定、授权和冻结版本，不触发流程及其业务服务。 */
@Service
@RequiredArgsConstructor
public class WorkflowReadinessService implements WorkflowReadiness {
    private final BindingMapper bindings;
    private final ReleaseMapper releases;
    private final BusinessDirectory businesses;
    private final FlowPrivilegeService privilege;

    @Override
    public void verify(Map<String, Integer> businessVersions) {
        new TreeMap<>(businessVersions).forEach((business, version) -> {
            bindings.shareBusiness(business);
            var provider = businesses.requireDesign(business);
            var routes = bindings.selectList(new LambdaQueryWrapper<BindingEntity>()
                    .eq(BindingEntity::getBusinessType, business).eq(BindingEntity::getEnabled, true));
            check(!routes.isEmpty(), "请先为必审单据配置并启用适用方案：" + provider.name());
            for (var route : routes) {
                var release = DesignService.require(releases.selectById(route.getReleaseId()));
                check(business.equals(release.getBusinessType()) && version.toString().equals(FlowRules.read(release.getModel()).path("businessRevision").asText()),
                        "启用方案未绑定当前单据版本：" + route.getName());
                privilege.reviewRelease(provider, release, true);
            }
        });
    }
}
