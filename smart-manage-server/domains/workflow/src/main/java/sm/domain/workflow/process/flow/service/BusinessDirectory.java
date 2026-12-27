package sm.domain.workflow.process.flow.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.system.workflow.WorkflowBusiness;

/** 显式业务声明，重复标识在装配时拒绝。 */
@Component
class BusinessDirectory {
    private final Map<String, WorkflowBusiness> entries;
    BusinessDirectory(List<WorkflowBusiness> providers) {
        entries = providers.stream().collect(Collectors.toUnmodifiableMap(WorkflowBusiness::key, Function.identity()));
    }

    WorkflowBusiness require(String key) {
        if (key == null || !entries.containsKey(key)) {
            throw FlowRules.invalid("未安装相应的业务单据");
        }
        return entries.get(key);
    }

    // 只按已授权的持久化业务键取值。卸载业务模块后保留原流程供查看。
    BusinessVO boundBusiness(String businessType, FeaturePathReader features) {
        return java.util.Optional.ofNullable(businessType == null ? null : entries.get(businessType))
                .flatMap(provider -> features.findBoundPath(provider.featureKey()).map(path -> assembleBusiness(provider, path)))
                .orElse(null);
    }

    BusinessVO assembleBusiness(WorkflowBusiness provider, FeaturePath path) {
        var view = new BusinessVO();
        view.setDirectoryHidden(!path.visible());
        view.setKey(provider.key());
        view.setName(provider.name());
        view.setDomainId(path.domainId());
        view.setDomainName(path.domainName());
        view.setDomainSeq(path.domainSeq());
        view.setAppId(path.appId());
        view.setAppName(path.appName());
        view.setAppSeq(path.appSeq());
        view.setFeatureId(path.featureId());
        view.setFeatureKey(path.featureKey());
        view.setFeatureName(path.featureName());
        view.setFeatureSeq(path.featureSeq());
        view.setConditionFields(provider.conditionFields());
        view.setConditionLabels(provider.conditionLabels());
        view.setDetailFields(provider.detailFields());
        view.setDetailLabels(provider.detailLabels());
        view.setRequiredAction(provider.requiredAction());
        return view;
    }

    Collection<WorkflowBusiness> providers() {
        return entries.values();
    }
}
