package sm.domain.workflow.process.flow.service;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.vo.BusinessServiceVO;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.system.workflow.WorkflowBusiness;

/** 显式业务声明，重复标识在装配时拒绝。 */
@Component
class BusinessDirectory {
    private final Map<String, WorkflowBusiness> entries;
    BusinessDirectory(List<WorkflowBusiness> providers) {
        // 模型以“提供方:服务编码”定位，分隔符不能出现在任一段中。
        for (var provider : providers) {
            String owner = provider.key();
            if (owner == null || owner.isBlank() || owner.contains(":")) {
                throw new IllegalStateException("流程业务标识不能为空或包含冒号");
            }
            var codes = new HashSet<String>();
            for (var service : provider.services()) {
                String code = service.code();
                if (code == null || code.isBlank() || code.contains(":") || !codes.add(code)) {
                    throw new IllegalStateException("业务服务编码无效或重复：" + owner + ":" + code);
                }
            }
        }
        entries = providers.stream().collect(Collectors.toUnmodifiableMap(WorkflowBusiness::key, Function.identity()));
    }

    WorkflowBusiness require(String key) {
        if (key == null || !entries.containsKey(key)) {
            throw FlowRules.invalid("未安装相应的业务单据");
        }
        return entries.get(key);
    }

    private record Entry(WorkflowBusiness provider, FeaturePath path) {
    }

    // 一次批量读取全部可见路径，保留功能目录的层级和顺序。同一功能下按业务标识稳定排序。
    private List<Entry> visibleEntries(FeaturePathReader features) {
        var byFeature = entries.values().stream().sorted(Comparator.comparing(WorkflowBusiness::key))
                .collect(Collectors.groupingBy(WorkflowBusiness::featureKey));
        return features.findVisiblePaths(byFeature.keySet()).stream()
                .flatMap(path -> byFeature.get(path.featureKey()).stream().map(provider -> new Entry(provider, path)))
                .toList();
    }

    List<BusinessVO> visibleBusinesses(FeaturePathReader features) {
        var visible = visibleEntries(features);
        var services = assembleServices(visible.stream());
        return visible.stream().map(entry -> assembleBusiness(entry, services)).toList();
    }

    // 只有从已保存定义核实的来源才可补入目录，其他隐藏单据即使提供公开服务也不参与。
    private List<Entry> designEntries(FeaturePathReader features, String boundType) {
        var visible = visibleEntries(features);
        if (boundType == null || visible.stream().anyMatch(entry -> boundType.equals(entry.provider().key()))) {
            return visible;
        }
        var provider = require(boundType);
        return features.findBoundPath(provider.featureKey())
                .map(path -> Stream.concat(visible.stream(), Stream.of(new Entry(provider, path))).toList())
                .orElse(visible);
    }

    Collection<WorkflowBusiness> designProviders(FeaturePathReader features, String boundType) {
        return designEntries(features, boundType).stream().map(Entry::provider).toList();
    }

    List<BusinessServiceVO> selectableServices(String businessType, FeaturePathReader features, String boundType) {
        var visible = designEntries(features, boundType);
        if (visible.stream().noneMatch(entry -> entry.provider().key().equals(businessType))) {
            return List.of();
        }
        return allowedServices(businessType, assembleServices(visible.stream()));
    }

    // 仅在已授权的持久化绑定上回显本单据隐藏后的元数据，不把隐藏提供方的服务扩散到其他单据。
    BusinessVO boundBusiness(String businessType, FeaturePathReader features) {
        var provider = businessType == null ? null : entries.get(businessType);
        if (provider == null) {
            return null;
        }
        var available = designEntries(features, businessType);
        return available.stream().filter(entry -> businessType.equals(entry.provider().key())).findFirst()
                .map(entry -> assembleBusiness(entry, assembleServices(available.stream()))).orElse(null);
    }

    private static List<BusinessServiceVO> assembleServices(Stream<Entry> providers) {
        return providers.flatMap(entry -> {
            var provider = entry.provider();
            var path = entry.path();
            return provider.services().stream().sorted(Comparator.comparing(WorkflowBusiness.BusinessService::code))
                    .map(service -> new BusinessServiceVO(service.key(provider.key()), provider.key(), provider.name(),
                            service.code(), service.name(), service.privateToDocument(), service.writes(), service.inputs(), service.output(),
                            path.domainId(), path.domainName(), path.domainSeq(), path.appId(), path.appName(), path.appSeq(),
                            path.featureId(), path.featureName(), path.featureSeq()));
        }).toList();
    }

    private static List<BusinessServiceVO> allowedServices(String businessType, List<BusinessServiceVO> services) {
        return services.stream().filter(service -> !service.privateToDocument() || service.owner().equals(businessType)).toList();
    }

    private static BusinessVO assembleBusiness(Entry entry, List<BusinessServiceVO> services) {
        var provider = entry.provider();
        var path = entry.path();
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
        view.setServices(allowedServices(provider.key(), services));
        return view;
    }

    Collection<WorkflowBusiness> providers() {
        return entries.values();
    }
}
