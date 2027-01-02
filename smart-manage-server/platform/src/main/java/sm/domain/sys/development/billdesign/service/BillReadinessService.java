package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper.RegisteredRelease;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowReadiness.Coverage;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只读解析正式版本。工作台只需业务语义，不接触物理映射、插件参数、审批正文和编号流水。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillReadinessService {
    private final BillDesignMapper designs;
    private final BillReleaseChecks checks;
    private final BillWorkflowReadiness workflows;
    private final BillDataReadiness data;
    private final CurrentUserContext current;
    private final BillDefinitionCodec codec;
    private final BillFieldAccessService fieldAccess;
    private final BillObjectCatalogService catalog;
    private final BillPlugins plugins;
    private final BillObjectDefinitions definitions;
    private final sm.domain.sys.development.billdesign.contract.BillProjection projection;

    public Statistic inspectProjection(String key, int version, java.util.Set<String> fields, Long orgId, Long userId) {
        var descriptor = catalog.describe(key);
        check(descriptor.version() == version && projection.supports(descriptor), "来源单据已换版或缺少批量查询能力");
        if ("CODE".equals(descriptor.definitionSource())) {
            return new Statistic(descriptor.name(), null, null, true, true);
        }
        var model = codec.read(designs.designRelease(key).definition());
        var access = userId == null ? BillFieldAccess.UNRESTRICTED : fieldAccess.resolve(model, orgId, userId);
        var unavailable = model.entities().stream().flatMap(section -> section.fields().stream()).filter(field -> fields.contains(field.id()) && !access.readable(field.id())).findFirst();
        return new Statistic(model.name(), model.dataPolicy(), unavailable.map(BillDefinitionForm.Field::name).orElse(null), unavailable.isEmpty());
    }

    public record Command(String source, String key, String name, int version) {
    }

    public record ServiceStep(String id, String handler, String entity, boolean preparation) {
    }

    public record CommandCheck(String permission, boolean allowed, List<ServiceStep> steps) {
    }

    public record Client(String id, String key, String event) {
    }

    /** 仅取正式操作入口。不能从草稿补回已下线的命令或服务。 */
    public List<Command> commands(String application) {
        return designs.registeredReleases(application + ".").stream().filter(item -> item.definition() != null)
                .flatMap(item -> BillActions.custom(codec.read(item.definition())).stream().filter(command -> Boolean.TRUE.equals(command.enabled()))
                        .map(command -> new Command(item.key(), command.id(), command.name(), item.version())))
                .toList();
    }

    /** 直接复用已核对的发布模型，避免配置检查为每个对象重复加载一次完整快照。 */
    private static List<Client> clients(BillDefinitionForm model) {
        return model.plugins().stream().filter(item -> item.enabled() && (item.event().startsWith("form.") || item.event().startsWith("list.")))
                .map(item -> new Client(item.id(), item.key(), item.event())).toList();
    }

    /** 按目标任职核对主操作与所有步骤的输入输出，绝不调用处理器。 */
    public CommandCheck command(String key, String id, Long orgId, Long userId) {
        var model = codec.read(designs.designRelease(key).definition());
        var command = BillActions.custom(model).stream().filter(item -> item.id().equals(id) && Boolean.TRUE.equals(item.enabled())).findFirst();
        check(command.isPresent(), "命令已停用或移除，请重新选择");
        var selected = command.orElseThrow();
        plugins.commands.validate(model);
        var catalog = plugins.commands.catalog().stream().collect(java.util.stream.Collectors.toMap(item -> item.key(), item -> item.preparation()));
        var steps = new ArrayList<ServiceStep>();
        steps.add(new ServiceStep(selected.id(), selected.handler(), null, catalog.get(selected.handler())));
        if (selected.steps() != null) {
            selected.steps().forEach(step -> steps.add(new ServiceStep(step.id(), step.handler(), step.entityId(), catalog.get(step.handler()))));
        }
        var fields = userId == null ? BillFieldAccess.UNRESTRICTED : fieldAccess.resolve(model, orgId, userId);
        return new CommandCheck(selected.permission(), plugins.commands.allowed(selected, fields), List.copyOf(steps));
    }

    /** 与跨单据运行目录采用相同的应用边界。同应用可按上线后的发布版预测。 */
    public BillDescriptor dependency(String owner, String key) {
        return definitions.describeReference(owner, key);
    }

    public BillFieldAccess fields(String key, Long orgId, long userId) {
        return fieldAccess.resolve(codec.read(designs.designRelease(key).definition()), orgId, userId);
    }

    public record Statistic(String sourceName, BillDataPolicy policy, String metricName, boolean readable, boolean code) {
        public Statistic(String sourceName, BillDataPolicy policy, String metricName, boolean readable) {
            this(sourceName, policy, metricName, readable, false);
        }
    }

    /** 仅检查报表运行用到的正式定义与指标，保留开发中应用的上线预测。不能调用会锁单的运行查询。 */
    public Statistic inspectStatistic(BillStatistics.Spec spec, Long orgId, Long userId) {
        var release = designs.designRelease(spec.objectKey());
        check(release != null, "缺少统计来源的发布记录或功能登记");
        check(release.publishedVersion() == spec.version(), "来源单据已换版，报表绑定版本 " + spec.version() + "，当前版本 " + release.publishedVersion() + "，请重新核对并发布报表");
        var model = codec.read(release.definition());
        check(spec.objectKey().equals(model.objectKey()), "统计来源与单据登记不一致");
        var metric = BillStatisticChecks.resolve(model, spec).metric();
        boolean readable = metric == null || userId == null || fieldAccess.resolve(model, orgId, userId).readable(metric.id());
        return new Statistic(model.name(), model.dataPolicy(), metric == null ? null : metric.name(), readable);
    }

    public record Dataset(String key, String name, int version, boolean global, boolean automatic, boolean populated, List<String> dependencies) {
    }

    public record Finding(boolean blocked, String check, String reason, String location) {
    }

    /** 普通单据和代码对象不作为初始化数据集。只读取已发布的资料和依赖，不预先授予业务访问权。 */
    public List<Dataset> datasets(String application, long orgId) {
        return designs.registeredReleases(application + ".").stream().flatMap(item -> dataset(item, orgId).stream()).toList();
    }

    public Optional<Dataset> dataset(String key, long orgId) {
        var release = designs.registeredRelease(key);
        check(release != null, "缺少正式业务对象 " + key);
        return dataset(release, orgId);
    }

    private Optional<Dataset> dataset(RegisteredRelease release, long orgId) {
        return checks.inspectDataset(release).map(confirmed -> {
            var model = confirmed.model();
            var dependencies = confirmed.targets().stream().filter(item -> item.masterData() != null).map(BillDescriptor::objectKey).sorted().toList();
            return new Dataset(model.objectKey(), model.name(), release.version(), model.masterData().global(), model.numbering() != null,
                    data.populated(model, release.version(), orgId), dependencies);
        });
    }

    public List<Finding> checkInputs(ObjectInfo info, Long orgId, Long userId, boolean submit, boolean creating) {
        return data.checkInputs(info, orgId == null ? current.getOrgId() : orgId, userId, submit, creating);
    }

    public record ObjectInfo(String key, String name, int version, boolean master, List<String> operations, BillDataPolicy policy,
            boolean automatic, boolean numberReady, Boolean attachmentRequired, boolean attachmentReady, boolean workflow,
            List<Reference> references, boolean hasServerPlugins, List<Client> clients) {
        public ObjectInfo(String key, String name, int version, boolean master, List<String> operations, BillDataPolicy policy,
                boolean automatic, boolean numberReady, Boolean attachmentRequired, boolean attachmentReady, boolean workflow,
                List<Reference> references, boolean hasServerPlugins) {
            this(key, name, version, master, operations, policy, automatic, numberReady, attachmentRequired, attachmentReady, workflow, references, hasServerPlugins, List.of());
        }
    }

    public record Reference(String key, String name, boolean master, boolean code, boolean saveRequired, boolean submitRequired) {
        static Reference of(BillDefinitionForm model, BillDescriptor target) {
            // 单据体允许为空。只有单头无条件必填的引用才能在没有业务输入时判定为阻断。
            var fields = model.entities().getFirst().fields().stream()
                    .filter(field -> field.objectRef() != null && target.objectKey().equals(field.objectRef().objectKey())).toList();
            return new Reference(target.objectKey(), target.name(), target.masterData() != null, "CODE".equals(target.definitionSource()),
                    fields.stream().anyMatch(field -> BillFieldChecks.needsValue(field, false)),
                    fields.stream().anyMatch(field -> BillFieldChecks.needsValue(field, true)));
        }
    }

    public ObjectInfo inspect(String key) {
        var release = designs.registeredRelease(key);
        check(release != null, "尚无可用的发布版本");
        var confirmed = checks.inspect(release, false);
        var model = confirmed.model();
        var targets = confirmed.targets().stream().map(item -> Reference.of(model, item)).toList();
        boolean server = model.plugins().stream().anyMatch(item -> item.enabled() && !item.event().startsWith("form.") && !item.event().startsWith("list."));
        var operations = new ArrayList<>(model.operations());
        BillActions.custom(model).stream().filter(command -> Boolean.TRUE.equals(command.enabled())).forEach(command -> operations.add(command.permission()));
        return new ObjectInfo(key, model.name(), release.version(), model.hasMasterData(), List.copyOf(operations), model.dataPolicy(),
                model.numbering() != null, confirmed.numberReady(), model.attachments() == null ? null : model.attachments().requiredOnSubmit(), confirmed.attachmentReady(),
                model.workflowEnabled(), targets, server, clients(model));
    }

    public void requireWorkflow() {
        workflows.requireAvailable();
    }

    public Coverage routing(String key, int version, Long orgId) {
        return workflows.inspect(key, version, orgId);
    }
}
