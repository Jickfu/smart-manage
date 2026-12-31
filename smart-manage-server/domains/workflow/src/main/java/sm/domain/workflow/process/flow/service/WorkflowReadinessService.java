package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.TreeSet;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness;
import sm.system.workflow.WorkflowReadiness;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 与适用方案切换共用业务锁。只检查绑定、授权和冻结版本，不触发流程及其业务服务。 */
@Service
@RequiredArgsConstructor
public class WorkflowReadinessService implements WorkflowReadiness {
    private final BindingMapper bindings;
    private final ReleaseMapper releases;
    private final BusinessDirectory businesses;
    private final OrgReferenceReader organizations;
    private final FlowPrivilegeService privilege;

    @Override
    public Coverage lockAndInspect(String business, int version, TargetCheck checkTarget) {
        bindings.shareBusiness(business);
        return inspect(business, version, null, checkTarget);
    }

    @Override
    public Coverage inspect(String business, int version, Long orgId, TargetCheck checkTarget) {
        var provider = businesses.requireDesign(business);
        var active = SubmissionService.active(bindings, business);
        var selected = candidates(active, orgId, organizations);
        var routes = selected.routes();
        check(!routes.isEmpty(), orgId == null ? "请先为必审单据配置并启用适用方案：" + provider.name() : "当前任职组织没有可用的审批方案");
        var resolved = new HashMap<WorkflowBusiness.BusinessService, String>();
        var targets = new TreeSet<String>();
        var reviewed = new HashMap<Long, FlowGraph>();
        var warnings = new ArrayList<>(selected.warnings());
        int count = 0;
        for (var route : routes) {
            try {
                SubmissionService.requireActiveOrganization(route, orgId, organizations);
                // 多个组织和条件可绑定同一不可变发布版本。组织逐条检查，图和服务授权只解析一次。
                if (!reviewed.containsKey(route.getReleaseId())) {
                    var release = DesignService.require(releases.selectById(route.getReleaseId()));
                    check(business.equals(release.getBusinessType()) && Integer.toString(version).equals(FlowRules.read(release.getModel()).path("businessRevision").asText()),
                            "启用方案未绑定当前单据版本：" + route.getName());
                    var graph = privilege.reviewRelease(provider, release, true);
                    // 一个方案的全部写入依赖都有效后才合并目标，避免把失效分支的目标算到可用方案上。
                    var checked = graph.versionedWrites().stream()
                            .map(service -> resolved.computeIfAbsent(service, checkTarget::resolve)).toList();
                    targets.addAll(checked);
                    reviewed.put(route.getReleaseId(), graph);
                }
                count++;
            } catch (BizException failure) {
                // 上线须逐项核实。人员检查只有最高优先级的无条件项一定会参与匹配，较低的兜底项也可能被跳过。
                if (orgId == null || !conditional(route) && route.getPriority().equals(routes.getFirst().getPriority())) {
                    throw failure;
                }
                warnings.add("若命中方案“" + route.getName() + "”将无法提交：" + failure.getMsg());
            }
        }
        check(!reviewed.isEmpty(), "当前任职组织没有可用的审批方案：" + String.join("；", warnings));
        return new Coverage(count, !warnings.isEmpty() || routes.stream().anyMatch(WorkflowReadinessService::conditional),
                List.copyOf(targets), List.copyOf(warnings), allowed -> reviewed.values().stream()
                        .anyMatch(graph -> graph.hasWritePath(service -> allowed.contains(resolved.get(service)))));
    }

    record Candidates(List<BindingEntity> routes, List<String> warnings) {
    }

    /** 人员检查只保留可能单独胜出的方案。配置检查与上线须逐一核实全部启用方案。 */
    static Candidates candidates(List<BindingEntity> active, Long orgId, OrgReferenceReader organizations) {
        if (orgId == null) {
            return new Candidates(active, List.of());
        }
        var possible = new ArrayList<BindingEntity>();
        Integer guaranteed = null;
        int unconditional = 0;
        for (var route : active) {
            if (guaranteed != null && route.getPriority() < guaranteed) {
                break;
            }
            if (!SubmissionService.covers(route, orgId, organizations)) {
                continue;
            }
            if (!conditional(route)) {
                guaranteed = route.getPriority();
                unconditional++;
            }
            possible.add(route);
        }
        if (guaranteed != null) {
            // 同档有无条件方案时，条件项命中就冲突，不可能独自胜出。两个无条件项会使整档失效。
            int priority = guaranteed;
            if (unconditional > 1) {
                possible.removeIf(route -> route.getPriority() == priority);
                check(!possible.isEmpty(), "当前组织存在相同优先级的无条件审批方案");
                return new Candidates(possible, List.of("若进入优先级 " + priority + "，多个无条件方案将发生冲突"));
            }
            if (possible.removeIf(route -> route.getPriority() == priority && conditional(route))) {
                return new Candidates(possible, List.of("优先级 " + priority + " 已有无条件方案，同级条件命中时将发生冲突"));
            }
        }
        return new Candidates(possible, List.of());
    }

    private static boolean conditional(BindingEntity route) {
        return route.getCondition() != null && !route.getCondition().isBlank();
    }
}
