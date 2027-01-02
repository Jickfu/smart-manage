package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Endpoint;
import sm.domain.sys.development.billconversion.util.ConversionJson;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.common.DraftConflict;
import sm.domain.sys.development.formula.contract.FormulaCalls;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness.BusinessService;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 应用方案中的转换规则只携带语义定义。两端单据在目标环境的实际发布版本由服务端解析。 */
@Service
@AdministratorOnly
public class ConversionDeliveryService implements ConversionDelivery {
    private final BillConversionMapper mapper;
    private final ConversionWriter writer;
    private final ConversionPlanning planning;
    private final JsonMapper json;
    private final JsonMapper reader;

    ConversionDeliveryService(BillConversionMapper mapper, ConversionWriter writer, ConversionPlanning planning, JsonMapper json) {
        this.mapper = mapper;
        this.writer = writer;
        this.planning = planning;
        this.json = json;
        this.reader = ConversionJson.strictReader(json);
    }

    @Override
    public List<Item> published() {
        return mapper.published();
    }

    @Override
    public Resource find(String number) {
        var local = mapper.publication(number);
        if (local == null) {
            return null;
        }
        if (local.publishedVersion() == 0) {
            return new Resource(new Item(number, local.name(), local.sourceKey(), local.targetKey(), 0, 0, 0, true, null), null);
        }
        var snapshot = publishedSnapshot(local);
        var external = externalCodes(snapshot);
        var item = new Item(number, local.name(), local.sourceKey(), local.targetKey(), snapshot.source().version(), snapshot.target().version(),
                local.publishedVersion(), local.changed(), external.keySet().stream().findFirst().orElse(null));
        var resource = new Resource(item, json.writeValueAsString(snapshot.rule()), external);
        // 方案发布必须以原规则冻结的能力为准，不能默默带入已经变更的代码实现。
        for (var endpoint : List.of(snapshot.rule().source(), snapshot.rule().target())) {
            if (external.containsKey(endpoint.objectKey())) {
                external(resource, endpoint);
            }
        }
        return resource;
    }

    private ConversionSnapshot publishedSnapshot(BillConversionMapper.Publication local) {
        check(local.definition() != null, "未找到转换规则发布记录：" + local.number());
        var snapshot = json.readValue(local.definition(), ConversionSnapshot.class);
        ConversionConstants.requirePortable(snapshot, local.number());
        return snapshot;
    }

    @Override
    public Plan plan(Resource source, Map<String, BillDescriptor> candidates) {
        return prepare(source, candidates, false);
    }

    @Override
    public Resource draft(String number) {
        var entity = mapper.draftByNumber(number);
        check(entity != null, "未找到转换规则草稿：" + number);
        var snapshot = json.readValue(entity.getDraft(), ConversionSnapshot.class);
        var codes = externalCodes(snapshot);
        var item = new Item(number, entity.getName(), entity.getSourceKey(), entity.getTargetKey(),
                snapshot.source().version(), snapshot.target().version(), entity.getPublishedVersion(), entity.getChanged(), codes.keySet().stream().findFirst().orElse(null));
        return new Resource(item, json.writeValueAsString(snapshot.rule()), codes);
    }

    @Override
    public Resource remap(Resource source, String number, Map<String, String> references) {
        var rule = read(source);
        var old = source.item();
        var from = new Endpoint(references.getOrDefault(old.sourceKey(), old.sourceKey()), old.sourceVersion());
        var to = new Endpoint(references.getOrDefault(old.targetKey(), old.targetKey()), old.targetVersion());
        var copy = new ConversionRuleForm(rule.schemaVersion(), from, to, rule.bizDate(), rule.condition(), rule.entries(), rule.mappings(), rule.plugins(), rule.allowRepeat(), rule.writebacks(), rule.grouping());
        return new Resource(new Item(number, old.name(), from.objectKey(), to.objectKey(), from.version(), to.version(), old.version(), false, old.codeKey()),
                json.writeValueAsString(copy), source.externalCodes());
    }

    @Override
    public Plan planDraft(Resource source, Map<String, BillDescriptor> candidates) {
        check(source.equals(draft(source.item().number())), "转换草稿已变化，请重新核对");
        return prepare(source, candidates, true);
    }

    private Plan prepare(Resource source, Map<String, BillDescriptor> candidates, boolean localDraft) {
        var original = localDraft ? parse(source.definition()) : read(source);
        var from = candidate(source, original.source(), candidates);
        var to = candidate(source, original.target(), candidates);
        var rebound = rebind(original, from, to);
        var snapshot = ConversionPlanning.snapshot(rebound, from, to);
        writer.validateDraft(snapshot);
        if (!localDraft) {
            ConversionConstants.requirePortable(snapshot, source.item().number());
        }
        writer.validatePublication(snapshot);
        return compare(source.item(), snapshot, localDraft);
    }

    private Plan compare(Item item, ConversionSnapshot snapshot, boolean localDraft) {
        var local = mapper.publication(item.number());
        int previousVersion = 0;
        String previous = null;
        boolean changed = true;
        if (localDraft) {
            check(local != null, "转换规则不存在");
        }
        if (local != null && (!localDraft || local.publishedVersion() > 0)) {
            check(local.sourceKey().equals(item.sourceKey()) && local.targetKey().equals(item.targetKey()), "已保存的规则不能修改源、目标对象：" + item.number());
            DraftConflict.require(localDraft || local.publishedVersion() > 0 && !local.changed(), local.publishedVersion(), "转换规则有未发布的草稿：" + item.number());
            var installed = localDraft ? json.readValue(local.definition(), ConversionSnapshot.class) : publishedSnapshot(local);
            previousVersion = local.publishedVersion();
            previous = json.writeValueAsString(installed.rule());
            changed = !local.name().equals(item.name()) || !snapshot.equals(installed);
        }
        var rule = snapshot.rule();
        var dependencies = new ArrayList<String>();
        dependencies.add(snapshot.source().name() + "（" + item.sourceKey() + "） → " + snapshot.target().name() + "（" + item.targetKey() + "）");
        for (var endpoint : List.of(snapshot.source(), snapshot.target())) {
            if ("CODE".equals(endpoint.definitionSource())) {
                dependencies.add("包外代码单据 " + endpoint.objectKey() + " 第 " + endpoint.version() + " 版，" + (endpoint.entries().isEmpty()
                        ? "无分录"
                        : endpoint.supportsPushReceipt() ? "支持分录回执" : "不支持分录回执"));
            }
        }
        dependencies.add("字段映射 " + rule.mappings().size() + " 项，累计反写 " + rule.writebacks().size() + " 项");
        dependencies.add(rule.allowRepeat() ? "允许重复下推" : "禁止重复下推");
        for (var entry : rule.entries()) {
            if (entry.hasQuantityBinding()) {
                dependencies.add("分次下推 " + entry.sourceEntryId() + "." + entry.sourceQuantityFieldId() + " → " + entry.targetEntryId() + "." + entry.targetQuantityFieldId());
            }
        }
        for (var mapping : rule.mappings()) {
            var target = mapping.target();
            dependencies.add(target.scope() + "." + target.fieldId() + " ← " + describe(mapping));
        }
        rule.writebacks().forEach(writeback -> dependencies.add("反写 " + writeback.sourceFieldId() + " ← " + writeback.targetFieldId()));
        rule.plugins().forEach(plugin -> dependencies.add("转换插件 " + plugin.key() + (plugin.enabled() ? "" : "（停用）")));
        FormulaCalls.keys(json.valueToTree(rule)).forEach(key -> dependencies.add("函数 " + key));
        // 插件参数等映射的键顺序可以不同。未重发时必须沿用本地正文，保证方案基线与实际发布记录一致。
        String definition = changed ? json.writeValueAsString(rule) : previous;
        return new Plan(item.number(), previousVersion, changed ? previousVersion + 1 : previousVersion, changed, definition, previous, dependencies);
    }

    private static String describe(ConversionRuleForm.Mapping mapping) {
        var aggregate = mapping.aggregate();
        if (aggregate == null) {
            return describe(mapping.value());
        }
        // 计数只依赖源行集合，按规则语法没有取值表达式。
        String scope = aggregate.sourceEntryId();
        return switch (aggregate.mode()) {
            case "COUNT" -> scope + " 计数";
            case "SUM" -> scope + " 合计（" + describe(mapping.value()) + "）";
            case "FIRST" -> scope + " 首行（" + describe(mapping.value()) + "）";
            default -> throw new IllegalStateException("未识别已编译的聚合方式");
        };
    }

    /** 安装记录保留字段路径与取值方式，不复制固定值、条件正文等配置数据。 */
    private static String describe(ConversionRuleForm.Value value) {
        return switch (value.kind()) {
            case "FIELD" -> value.scope() + "." + value.fieldId() + (value.propertyId() == null ? "" : "." + value.propertyId());
            case "HEADER" -> "系统字段 " + value.key();
            case "FUNCTION" -> "函数 " + value.key();
            case "CONDITION" -> "条件取值";
            case "LITERAL" -> "固定值";
            case "NULL" -> "空值";
            default -> value.kind();
        };
    }

    @Override
    public List<String> affected(Set<String> changedKeys) {
        return changedKeys.isEmpty() ? List.of() : mapper.affected(changedKeys);
    }

    @Override
    public BusinessService workflowService(Item item, int version, String sourceName, String targetName) {
        return ConversionWorkflowServices.declaration(item.number(), item.name(), version, item.sourceKey(), sourceName, item.targetKey(), targetName);
    }

    @Override
    public void lock(Set<String> numbers) {
        requireTransaction();
        for (String number : numbers.stream().sorted().toList()) {
            mapper.reserve(number);
            mapper.lockByNumber(number);
        }
    }

    @Override
    public void install(Resource source, Plan plan) {
        write(source, plan, false);
    }

    @Override
    public void publishDraft(Resource source, Plan plan) {
        write(source, plan, true);
    }

    private void write(Resource source, Plan plan, boolean localDraft) {
        requireTransaction();
        var original = localDraft ? parse(source.definition()) : read(source);
        String number = source.item().number();
        var current = mapper.lockByNumber(number);
        if (localDraft) {
            check(source.equals(draft(number)), "转换规则草稿发生变化，请重新预检");
        }
        // 预检可能使用尚未发布的候选单据。实际写入前必须拿本库已发布的描述重绑，并核对原计划。
        var actual = planning.lockDelivery(parse(plan.definition()));
        check(source.externalCodes().equals(externalCodes(actual)), "包外代码单据能力已变化，请重新预检：" + number);
        var rebound = rebind(original, actual.source(), actual.target());
        check(rebound.equals(actual.rule()) && plan.equals(compare(source.item(), actual, localDraft)), "转换规则或单据版本已变化，请重新预检：" + number);
        if (!plan.changed()) {
            return;
        }
        if (!localDraft) {
            ConversionConstants.requirePortable(actual, number);
        }
        int published = writer.install(current, number, source.item().name(), actual);
        check(published == plan.version(), "转换规则发布版本与预检结果不一致：" + number);
    }

    private ConversionRuleForm read(Resource source) {
        check(source != null && source.item() != null, "缺少转换规则信息");
        var item = source.item();
        ConversionWriter.checkIdentity(item.number(), item.name());
        check(item.version() > 0 && item.name().strip().equals(item.name()), "请提供已发布的转换规则");
        var rule = parse(source.definition());
        check(rule.source().objectKey().equals(item.sourceKey()) && rule.source().version() == item.sourceVersion()
                && rule.target().objectKey().equals(item.targetKey()) && rule.target().version() == item.targetVersion(), "转换规则两端单据与方案声明不符：" + item.number());
        check(source.externalCodes().isEmpty()
                ? item.codeKey() == null
                : source.externalCodes().size() == 1 && item.codeKey() != null && source.externalCodes().containsKey(item.codeKey())
                        && (item.codeKey().equals(item.sourceKey()) ^ item.codeKey().equals(item.targetKey())),
                "包外代码单据与规则端点不符：" + item.number());
        return rule;
    }

    private ConversionRuleForm parse(String definition) {
        check(definition != null && definition.length() <= 2_000_000, "转换规则缺失或内容过大");
        try {
            var rule = reader.readValue(definition, ConversionRuleForm.class);
            new ConversionStructure().verify(rule, List.of());
            return rule;
        } catch (JacksonException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "无法解析转换规则，请核对规则格式和字段");
        }
    }

    private static Map<String, String> externalCodes(ConversionSnapshot snapshot) {
        boolean sourceCode = "CODE".equals(snapshot.source().definitionSource());
        boolean targetCode = "CODE".equals(snapshot.target().definitionSource());
        check(!sourceCode || !targetCode, "方案中的转换规则须至少包含一端设计单据");
        if (!sourceCode && !targetCode) {
            return Map.of();
        }
        var code = sourceCode ? snapshot.source() : snapshot.target();
        return Map.of(code.objectKey(), capabilities(code));
    }

    private static String capabilities(BillDescriptor descriptor) {
        String structure = descriptor.entries().isEmpty() ? "HEAD" : "ROWS";
        return "CODE:" + structure + ":" + String.join(",", descriptor.operations().stream().map(Enum::name).sorted().toList());
    }

    private BillDescriptor external(Resource resource, Endpoint endpoint) {
        var descriptor = planning.externalCode(endpoint);
        check(capabilities(descriptor).equals(resource.externalCodes().get(endpoint.objectKey())), "包外代码单据操作或分录能力与规则发布时不符：" + endpoint.objectKey());
        return descriptor;
    }

    private BillDescriptor candidate(Resource resource, Endpoint endpoint, Map<String, BillDescriptor> candidates) {
        if (resource.externalCodes().containsKey(endpoint.objectKey())) {
            check(!candidates.containsKey(endpoint.objectKey()), "方案不能接管代码单据：" + endpoint.objectKey());
            return external(resource, endpoint);
        }
        var descriptor = candidates.get(endpoint.objectKey());
        check(descriptor != null && descriptor.objectKey().equals(endpoint.objectKey()) && "METADATA".equals(descriptor.definitionSource()), "转换规则需要包内单据：" + endpoint.objectKey());
        return descriptor;
    }

    private static ConversionRuleForm rebind(ConversionRuleForm rule, BillDescriptor source, BillDescriptor target) {
        check(rule.source().objectKey().equals(source.objectKey()) && rule.target().objectKey().equals(target.objectKey()), "转换规则的源、目标单据不符");
        return new ConversionRuleForm(rule.schemaVersion(), new Endpoint(source.objectKey(), source.version()), new Endpoint(target.objectKey(), target.version()),
                rule.bizDate(), rule.condition(), rule.entries(), rule.mappings(), rule.plugins(), rule.allowRepeat(), rule.writebacks(), rule.grouping());
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("转换规则安装须在方案的可写事务中执行");
        }
    }
}
