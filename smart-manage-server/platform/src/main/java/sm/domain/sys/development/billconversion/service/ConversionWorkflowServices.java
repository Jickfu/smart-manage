package sm.domain.sys.development.billconversion.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Release;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillReleaseCatalog;
import sm.domain.sys.development.billdesign.contract.BillWorkflowServices;
import sm.system.bill.StandardBillStatus;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusiness.ServiceContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 规则发布版本提供源单私有服务。流程冻结服务版本，执行时仍按当前申请人权限核验单据。 */
@Component
@RequiredArgsConstructor
class ConversionWorkflowServices implements BillWorkflowServices {
    private final BillPushMapper mapper;
    private final BillReleaseCatalog catalog;
    private final JsonMapper json;
    private final BillObjectGateway gateway;
    private final PushExecution execution;
    private final PushQuantities quantities;
    private final PushQuantityLedger ledger;

    @Override
    public Map<String, List<BusinessService>> services(Map<String, Integer> sourceVersions) {
        if (sourceVersions.isEmpty()) {
            return Map.of();
        }
        var bindings = mapper.candidates(sourceVersions.keySet()).stream()
                .map(release -> binding(release, sourceVersions))
                .filter(Objects::nonNull).toList();
        var byScope = bindings.stream().collect(Collectors.partitioningBy(item -> sameApplication(item.snapshot()),
                Collectors.mapping(item -> item.snapshot().target().objectKey(), Collectors.toSet())));
        var local = catalog.designVersions(byScope.get(true));
        var external = catalog.currentVersions(byScope.get(false));
        return bindings.stream().filter(item -> matches(item.snapshot().target(), sameApplication(item.snapshot()) ? local : external))
                .collect(Collectors.groupingBy(item -> item.snapshot().source().objectKey(), Collectors.mapping(Binding::service, Collectors.toUnmodifiableList())));
    }

    @Override
    public BusinessService releasedService(String objectKey, int definitionVersion, String code, String revision) {
        var released = resolve(objectKey, definitionVersion, code, revision);
        return released == null ? null : released.service();
    }

    private static boolean sameApplication(ConversionSnapshot snapshot) {
        String key = snapshot.source().objectKey();
        return snapshot.target().objectKey().startsWith(key.substring(0, key.lastIndexOf('.') + 1));
    }

    private static boolean matches(BillDescriptor descriptor, Map<String, Integer> versions) {
        return Integer.valueOf(descriptor.version()).equals(versions.get(descriptor.objectKey()));
    }

    @Override
    public BillDescriptor validateSubmission(String objectKey, int definitionVersion, BusinessService service) {
        // 只拦截新提交。历史实例仍须能解析原服务、查看材料和办理撤回、终止。
        var binding = resolve(objectKey, definitionVersion, service.code(), service.revision());
        // 目标版本由单据提供方登记审批依赖时加锁核对，不能用目录预检替代。
        check(binding != null && service.equals(binding.service()), "流程绑定的转换规则版本已失效");
        return binding.snapshot().target();
    }

    private Binding resolve(String objectKey, int definitionVersion, String code, String revision) {
        if (revision == null || !revision.matches("[1-9][0-9]{0,9}") || Long.parseLong(revision) > Integer.MAX_VALUE) {
            return null;
        }
        var release = mapper.serviceRelease(objectKey, code, Integer.parseInt(revision));
        return release == null ? null : binding(release, Map.of(objectKey, definitionVersion));
    }

    private record Binding(Release release, ConversionSnapshot snapshot, BusinessService service) {
    }

    private Binding binding(Release release, Map<String, Integer> sourceVersions) {
        var snapshot = json.readValue(release.definition(), ConversionSnapshot.class);
        var source = snapshot.source();
        var target = snapshot.target();
        // 当前自动节点声明仅接受一个来源ID、返回一个目标ID，不能静默丢弃分组结果或替用户填写分配参数。
        if (snapshot.rule().grouping() != null || !matches(source, sourceVersions) || !source.operations().contains(Operation.WORKFLOW)
                || !"METADATA".equals(source.definitionSource()) || !"METADATA".equals(target.definitionSource())) {
            return null;
        }
        var service = declaration(release.number(), release.name(), release.publishedVersion(), source.objectKey(), source.name(), target.objectKey(), target.name());
        return new Binding(release, snapshot, service);
    }

    static BusinessService declaration(String number, String name, int version, String sourceKey, String sourceName, String targetKey, String targetName) {
        return new BusinessService(number, name, List.of(idParameter(sourceKey, sourceName)), idParameter(targetKey, targetName),
                true, true, Integer.toString(version));
    }

    private static Parameter idParameter(String key, String name) {
        // 雪花 ID 按文本穿过流程变量与浏览器，不能转换为浮点数。
        return new Parameter(key.substring(key.lastIndexOf('.') + 1) + "Id", name + "ID", FieldType.TEXT, true);
    }

    @Override
    public String execute(ServiceContext context, BusinessService service, Map<String, Object> inputs, Approval approval) {
        String key = context.businessType();
        var binding = resolve(key, approval.definitionVersion(), service.code(), service.revision());
        check(binding != null && binding.service().equals(service), "流程绑定的转换规则版本已失效");
        check(Objects.equals(context.orgId(), approval.orgId()) && Objects.equals(context.applicantId(), approval.applicantId())
                && context.instanceId() != null && context.businessId() != null, "流程申请人、组织或审批轮次不匹配");
        long id = context.businessId();
        String input = service.inputs().getFirst().key();
        check(inputs.equals(Map.of(input, Long.toString(id))), "转换服务的源单ID必须是本轮审批的单据ID");
        var snapshot = binding.snapshot();
        var release = binding.release();
        execution.authorize(snapshot, id);
        var source = gateway.lockSource(key, approval.definitionVersion(), id);
        check(StandardBillStatus.SUBMITTED.getValue().equals(source.header().billStatus()), "只能在本轮审批中执行转换服务");

        // 即使规则允许主动重复下推，同一轮次重试或多个节点调用同一规则也只生成一个目标。
        ledger.lock(approval.orgId(), key, id, release.ruleId());
        var previous = mapper.workflow(approval.orgId(), key, id, context.instanceId(), release.ruleId());
        if (previous != null) {
            check(previous.getDeletedAt() == null, "本轮流程已生成的目标单已删除，不能自动重建");
            var target = snapshot.target();
            ledger.requireReadable(previous.getId(), key, target.objectKey());
            gateway.header(target.objectKey(), target.version(), previous.getTargetId());
            return previous.getTargetId().toString();
        }
        check(execution.available(snapshot, approval.orgId(), id, release.ruleId()), "已有有效目标单，此规则不允许重复下推");
        var plan = execution.compile(snapshot);
        // 后台不依赖工作线程的日期或会话，重试仍使用本轮源单的业务日期。
        var date = source.header().bizDate();
        var origin = new PushExecution.Origin(approval.orgId(), approval.applicantId(), release.ruleId(),
                release.publishedVersion(), date, null, context.instanceId());
        // 自动节点没有人工选行。只取符合条件的剩余量，重试在此之前已按审批轮次取回原结果。
        var usages = ledger.active(origin.orgId(), key, id, origin.ruleId());
        var remaining = PushQuantities.remaining(quantities.groups(plan, snapshot.target().objectKey(), source, usages, date));
        var candidate = execution.calculate(snapshot, plan, source, origin.orgId(), date, origin.ruleId(), origin.publishedVersion(), remaining);
        var created = execution.save(origin, source, snapshot, plan, candidate, remaining);
        return Long.toString(created.header().id());
    }
}
