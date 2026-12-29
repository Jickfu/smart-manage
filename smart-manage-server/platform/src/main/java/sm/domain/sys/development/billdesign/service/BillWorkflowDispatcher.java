package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.constant.UserConstant;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.development.billdesign.contract.BillWorkflowServices;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.ServiceContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 服务扩展不得从审批人会话、脚本入参或流程变量自行选择执行身份和组织。 */
@Component
@RequiredArgsConstructor
class BillWorkflowDispatcher {
    private final ObjectProvider<BillWorkflowServices> extensions;
    private final ObjectProvider<OrganizationMemberReader> members;
    private final ObjectProvider<UserReferenceReader> users;
    private final BillApprovalStore store;

    Map<String, List<BusinessService>> services(Map<String, Integer> versions) {
        var result = new HashMap<String, List<BusinessService>>();
        extensions.orderedStream().forEach(extension -> extension.services(versions).forEach((key, services) -> {
            // 设计单据的写服务只接受本单据的受信轮次，不能在其他单据的服务选择器中公开。
            check(versions.containsKey(key) && services.stream().allMatch(BusinessService::privateToDocument), "单据只能提供本单私有服务");
            result.computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(services);
        }));
        result.replaceAll((key, services) -> List.copyOf(services));
        return Map.copyOf(result);
    }

    record Bound(BillWorkflowServices provider, BusinessService service) {
    }

    Bound resolve(String key, int version, String code, String revision) {
        Bound result = null;
        for (var provider : extensions) {
            var service = provider.releasedService(key, version, code, revision);
            if (service != null) {
                check(result == null && service.privateToDocument() && service.code().equals(code) && revision != null && revision.equals(service.revision()),
                        "业务服务绑定冲突，请核对服务版本");
                result = new Bound(provider, service);
            }
        }
        return result;
    }

    BillWorkflowServices require(String key, int version, BusinessService service) {
        var bound = resolve(key, version, service.code(), service.revision());
        check(bound != null && bound.service().equals(service), "业务服务已失效，请核对发布版本");
        return bound.provider();
    }

    Object execute(BillDefinitionForm model, int version, ServiceContext context, BusinessService service, Map<String, Object> inputs) {
        check(model.objectKey().equals(context.businessType()) && context.businessId() != null && context.instanceId() != null,
                "业务服务与当前单据不匹配");
        var approval = store.lock(model, context.businessId(), context.instanceId()).approval();
        Long applicant = approval.applicantId();
        check(version == approval.definitionVersion() && Long.valueOf(approval.orgId()).equals(context.orgId())
                && applicant.equals(context.applicantId()) && applicant.equals(context.submitterId()), "服务调用与本轮审批的单据、申请人或组织不符");
        var provider = require(model.objectKey(), version, service);
        var user = users.getObject().requireEnabled(applicant);
        check(members.getObject().availableOrgIds(applicant).contains(approval.orgId()), "申请人已不在原单据组织有效任职");
        return BillWorkflowIdentity.run(applicant, approval.orgId(), UserConstant.SUPER_ADMIN.equals(user.username()),
                () -> provider.execute(context, service, inputs, approval));
    }
}
