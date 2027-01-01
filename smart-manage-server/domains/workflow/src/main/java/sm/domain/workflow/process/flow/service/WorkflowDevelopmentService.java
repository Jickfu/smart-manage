package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.workflow.process.flow.constant.FlowPermission;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowDevelopment;
import sm.system.workflow.WorkflowInstallation;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.has;
import static sm.domain.workflow.process.flow.service.FlowRules.read;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkflowDevelopmentService implements WorkflowDevelopment {
    private final DeliveryBaseline baseline;
    private final DeliveryCompiler compiler;
    private final DesignWriter writer;

    @Override
    public Plan prepare(WorkflowDelivery.Option source, String targetCode, WorkflowDelivery.Candidate candidate, Map<String, String> rules) {
        StpUtil.checkPermissionAnd(FlowPermission.DESIGN_DETAIL, FlowPermission.DESIGN_SAVE, FlowPermission.DESIGN_PUBLISH);
        var current = baseline.current(source.code());
        check(current.release() != null && current.version() == source.version() && current.release().getBusinessType().equals(source.business())
                && current.release().getName().equals(source.name()), "流程发布版本发生变化：" + source.code());
        boolean copy = !source.code().equals(targetCode);
        if (copy) {
            check(baseline.current(targetCode).design() == null, "目标流程编码已存在：" + targetCode);
        } else {
            check(source.business().equals(candidate.business().key()), "协同发布不能切换流程所属单据");
        }

        var model = FlowGraph.readModel(current.release().getModel());
        var frozen = new HashMap<String, String>();
        model.remove(List.of("approvalViewKey", "businessRevision"));
        for (var item : model.path("nodes")) {
            var node = (ObjectNode) item;
            var revision = node.remove("serviceRevision");
            if (revision != null) {
                frozen.put(node.path("id").asText(), revision.asText());
            }
            check(!copy || !has(node, "script"), "复制前请移除无法重映射的流程脚本：" + node.path("name").asText());
        }
        if (!copy) {
            check(current.design().getName().equals(source.name()) && read(current.design().getModel()).equals(model),
                    "流程有本地未发布修改，请先处理：" + source.code());
        }

        var details = new ArrayList<String>();
        String prefix = source.business() + ":";
        for (var item : model.path("nodes")) {
            var node = (ObjectNode) item;
            String service = node.path("service").asText("");
            if (!service.startsWith(prefix)) {
                continue;
            }
            String number = rules.get(service.substring(prefix.length()));
            check(number != null, "审批节点缺少转换规则映射：" + service);
            var previous = frozen.get(node.path("id").asText());
            var selected = candidate.ruleVersions().get(number);
            check(previous != null && selected != null, "审批节点缺少版本化转换服务：" + service);
            if (!previous.equals(selected.toString())) {
                details.add("节点 " + node.path("name").asText() + " 原冻结规则 " + service + " 版本 " + previous
                        + " 与所选规则版本 " + selected + " 不一致，确认计划后将重新绑定");
            }
            String target = candidate.business().key() + ":" + number;
            node.put("service", target);
            if (copy) {
                remapInput(node, ServiceBinding.declaration(candidate.business(), target));
            }
        }
        // 同库保留参与人声明，重新编译目标单据字段、服务签名、节点入参和变量。启用与核准单独办理。
        var compiled = compiler.compile(candidate, model, null, Set.of(), details);
        var published = compiled.graph().publication();
        int previous = copy ? 0 : current.version();
        int version = !copy && read(published).equals(read(current.release().getModel())) ? previous : previous + 1;
        details.add("复核参与人及适用范围。新版本不会启用审批或授予自动执行权限");
        return new Plan(source.code(), current.design().getId().toString(), targetCode, source.name(), candidate.business().key(), write(model), published,
                previous, version, current.digest(), List.copyOf(details));
    }

    /** 转换服务的唯一入参是源单 ID。复制时按目标服务声明重绑，变量和值仍由交付编译器校验。 */
    private static void remapInput(ObjectNode node, BusinessService service) {
        if (node.get("serviceInputs") instanceof ObjectNode inputs && inputs.size() == 1 && service.inputs().size() == 1) {
            var target = service.inputs().getFirst().key();
            if (!inputs.has(target)) {
                var source = inputs.properties().iterator().next().getKey();
                inputs.set(target, inputs.remove(source));
            }
        }
    }

    @Override
    public String publish(Plan plan) {
        DesignWriter.requireDeliveryTransaction();
        StpUtil.checkPermissionAnd(FlowPermission.DESIGN_DETAIL, FlowPermission.DESIGN_SAVE, FlowPermission.DESIGN_PUBLISH);
        // 未发布的编辑不会改变发布号。保存前连同设计版本、内容和名称一起复核，防止覆盖预检后的本地修改。
        var source = baseline.current(plan.source());
        check(source.release() != null && source.digest().equals(plan.evidence()), "流程定义或草稿发生变化，请重新预检");
        var current = plan.source().equals(plan.code()) ? source : baseline.current(plan.code());
        var candidate = new WorkflowInstallation.Plan(plan.code(), plan.name(), plan.business(), plan.model(), plan.previousVersion(), plan.version(), plan.publication());
        return writer.publishCandidate(current, candidate, false).getDefinitionId().toString();
    }
}
