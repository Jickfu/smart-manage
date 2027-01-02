package sm.domain.workflow.process.flow.service;

import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.springframework.stereotype.Component;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.vo.BusinessServiceVO;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowBusinessCatalog;

/** 静态提供方在装配时登记，发布式目录按请求读取。单条审批只解析所需的业务键。 */
@Component
class BusinessDirectory {
    private final Map<String, WorkflowBusiness> entries;
    private final List<WorkflowBusinessCatalog> catalogs;
    private final List<WorkflowBusinessCatalog> numberCatalogs;

    BusinessDirectory(List<WorkflowBusiness> providers, List<WorkflowBusinessCatalog> catalogs) {
        entries = index(providers.stream());
        entries.values().forEach(BusinessDirectory::validatedServices);
        this.catalogs = List.copyOf(catalogs);
        this.numberCatalogs = this.catalogs.stream().filter(WorkflowBusinessCatalog::supportsNumberChanges).toList();
    }

    private static Map<String, WorkflowBusiness> index(Stream<WorkflowBusiness> providers) {
        // 模型以“提供方:服务编码”定位，分隔符不能出现在任一段中。
        return providers.collect(Collectors.toUnmodifiableMap(provider -> {
            String owner = provider.key();
            if (owner == null || owner.isBlank() || owner.contains(":")) {
                throw new IllegalStateException("流程业务标识不能为空或包含冒号");
            }
            return owner;
        }, Function.identity()));
    }

    // 固定服务在装配期校验。运行期目录仅在列出或使用服务时解析，按单号查询任务无须加载所有转换规则。
    static List<WorkflowBusiness.BusinessService> validatedServices(WorkflowBusiness provider) {
        var services = provider.services();
        var codes = new HashSet<String>();
        for (var service : services) {
            String code = service.code();
            if (code == null || code.isBlank() || code.contains(":") || !codes.add(code)) {
                throw new IllegalStateException("业务服务编码无效或重复：" + provider.key() + ":" + code);
            }
        }
        return services;
    }

    WorkflowBusiness require(String key) {
        return find(key).orElseThrow(() -> FlowRules.invalid("未安装相应的业务单据"));
    }

    WorkflowBusiness requireDesign(String key) {
        return find(key, catalogs, true).orElseThrow(() -> FlowRules.invalid("未安装相应的业务单据"));
    }

    Optional<WorkflowBusiness> find(String key) {
        return find(key, catalogs, false);
    }

    Optional<WorkflowBusiness> numberProvider(String key) {
        return find(key, numberCatalogs, false);
    }

    private Optional<WorkflowBusiness> find(String key, List<WorkflowBusinessCatalog> sources, boolean design) {
        if (key == null) {
            return Optional.empty();
        }
        var result = entries.get(key);
        for (var catalog : sources) {
            var dynamic = design ? catalog.findForDesign(key) : catalog.find(key);
            if (dynamic.isPresent()) {
                if (result != null || !key.equals(dynamic.get().key())) {
                    throw new IllegalStateException("流程业务标识重复或与目录不符：" + key);
                }
                result = dynamic.get();
            }
        }
        return Optional.ofNullable(result);
    }

    private record Entry(WorkflowBusiness provider, FeaturePath path) {
    }

    // 一次批量读取全部可见路径，保留功能目录的层级和顺序。同一功能下按业务标识稳定排序。
    private static List<Entry> visibleEntries(FeaturePathReader features, Collection<WorkflowBusiness> providers) {
        var byFeature = providers.stream().sorted(Comparator.comparing(WorkflowBusiness::key))
                .collect(Collectors.groupingBy(WorkflowBusiness::featureKey));
        return features.findVisiblePaths(byFeature.keySet()).stream()
                .flatMap(path -> byFeature.get(path.featureKey()).stream().map(provider -> new Entry(provider, path)))
                .toList();
    }

    List<BusinessVO> visibleBusinesses(FeaturePathReader features) {
        var visible = visibleEntries(features, providers());
        var services = assembleServices(visible.stream());
        return visible.stream().map(entry -> assembleBusiness(entry, services)).toList();
    }

    private Map<String, WorkflowBusiness> serviceProviders(String businessType) {
        if (businessType == null) {
            return Map.of();
        }
        return catalogs.isEmpty()
                ? entries
                : index(Stream.concat(entries.values().stream(),
                        catalogs.stream().flatMap(catalog -> catalog.serviceProviders(businessType).stream())));
    }

    // 只有从已保存定义核实的来源才可补入目录，其他隐藏单据即使提供公开服务也不参与。
    private static List<Entry> designEntries(FeaturePathReader features, Map<String, WorkflowBusiness> candidates, String boundType) {
        var visible = visibleEntries(features, candidates.values());
        if (boundType == null || !candidates.containsKey(boundType) || visible.stream().anyMatch(entry -> boundType.equals(entry.provider().key()))) {
            return visible;
        }
        var provider = candidates.get(boundType);
        return features.findBoundPath(provider.featureKey())
                .map(path -> Stream.concat(visible.stream(), Stream.of(new Entry(provider, path))).toList())
                .orElse(visible);
    }

    record DesignProviders(WorkflowBusiness source, List<WorkflowBusiness> available) {
    }

    DesignProviders designProviders(FeaturePathReader features, String businessType, String boundType) {
        // 来源字段和本单可选服务必须出自同一次目录读取，不能在试算期间混用两个发布版本。
        var candidates = serviceProviders(businessType);
        var source = businessType == null ? null : candidates.get(businessType);
        FlowRules.check(source != null, "未安装相应的业务单据");
        return new DesignProviders(source, designEntries(features, candidates, boundType).stream().map(Entry::provider).toList());
    }

    List<BusinessServiceVO> selectableServices(String businessType, FeaturePathReader features, String boundType) {
        var candidates = serviceProviders(businessType);
        if (businessType == null || !candidates.containsKey(businessType)) {
            return List.of();
        }
        var visible = designEntries(features, candidates, boundType);
        if (visible.stream().noneMatch(entry -> entry.provider().key().equals(businessType))) {
            return List.of();
        }
        return allowedServices(businessType, assembleServices(visible.stream()));
    }

    // 仅在已授权的持久化绑定上回显本单据隐藏后的元数据，不把隐藏提供方的服务扩散到其他单据。
    BusinessVO boundBusiness(String businessType, FeaturePathReader features) {
        var candidates = serviceProviders(businessType);
        if (businessType == null || !candidates.containsKey(businessType)) {
            return null;
        }
        var available = designEntries(features, candidates, businessType);
        return available.stream().filter(entry -> businessType.equals(entry.provider().key())).findFirst()
                .map(entry -> assembleBusiness(entry, assembleServices(available.stream()))).orElse(null);
    }

    private static List<BusinessServiceVO> assembleServices(Stream<Entry> providers) {
        return providers.flatMap(entry -> {
            var provider = entry.provider();
            var path = entry.path();
            return validatedServices(provider).stream().sorted(Comparator.comparing(WorkflowBusiness.BusinessService::code))
                    .map(service -> new BusinessServiceVO(service.key(provider.key()), provider.key(), provider.name(),
                            service.code(), service.name(), service.revision(), service.privateToDocument(), service.writes(), service.inputs(), service.output(),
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
        view.setRevision(provider.revision());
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
        view.setFieldHints(provider.fieldHints());
        view.setServices(allowedServices(provider.key(), services));
        return view;
    }

    /** 流程业务标识允许不同于功能编码，不能按字符串前缀猜测其归属。 */
    Map<String, String> workspaceFeatures(Set<String> applications, FeaturePathReader features) {
        // 反向影响可能跨应用。批量读取已登记功能后按完整应用路径收窄，避免按应用逐条访问目录。
        var prefixes = applications.stream().map(app -> app.replace('.', '/') + "/").collect(Collectors.toSet());
        String prefix = prefixes.size() == 1 ? prefixes.iterator().next() : "";
        var paths = new java.util.HashMap<String, String>();
        entries.forEach((key, provider) -> paths.put(key, provider.featureKey()));
        for (var catalog : catalogs) {
            catalog.boundFeatureKeys(prefix).forEach((key, path) -> {
                if (paths.putIfAbsent(key, path) != null) {
                    throw new IllegalStateException("流程业务标识重复：" + key);
                }
            });
        }
        paths.values().removeIf(value -> prefixes.stream().noneMatch(value::startsWith));
        // 工作台只查询已保存的流程。隐藏功能仍须允许定位已有绑定和移出分组，新增候选仍走 visibleEntries。
        var registered = features.findBoundPaths(Set.copyOf(paths.values())).stream().map(FeaturePath::featureKey).collect(Collectors.toSet());
        paths.values().retainAll(registered);
        return paths;
    }

    Collection<WorkflowBusiness> providers() {
        return providers(catalogs);
    }

    Collection<WorkflowBusiness> numberProviders() {
        return providers(numberCatalogs);
    }

    private Collection<WorkflowBusiness> providers(List<WorkflowBusinessCatalog> sources) {
        if (sources.isEmpty()) {
            return entries.values();
        }
        return index(Stream.concat(entries.values().stream(), sources.stream().flatMap(catalog -> catalog.businesses().stream()))).values();
    }
}
