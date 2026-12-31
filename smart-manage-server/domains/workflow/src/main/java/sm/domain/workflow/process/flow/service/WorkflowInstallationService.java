package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowReview.Route;
import sm.system.workflow.WorkflowReview.Settings;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.expected;

/** 交付事务由应用方案持有。先持锁复核候选，单据和转换落地后才使用目标的正式目录发布流程、切换适用方案。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkflowInstallationService implements WorkflowInstallation {
    private final DesignMapper designs;
    private final BindingMapper bindings;
    private final OrganizationMemberReader members;
    private final OrgReferenceReader organizations;
    private final DeliveryBaseline local;
    private final DesignWriter writer;
    private final BusinessDirectory businesses;
    private final FlowPrivilegeService privilege;

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("流程安装必须参与应用方案事务");
        }
    }

    @Override
    public void lock(Set<String> bills, Set<String> codes) {
        requireTransaction();
        // 应用方案已按规则、单据顺序持锁。业务锁覆盖尚未创建的方案以及现场流程的启停和授权。
        new TreeSet<>(bills).forEach(bindings::lockBusiness);
        new TreeSet<>(codes).forEach(designs::lockCode);
        members.lockForWorkflowReview();
    }

    @Override
    public List<Installed> install(List<Plan> plans, Settings settings) {
        requireTransaction();
        var routes = settings.routes().stream().collect(Collectors.groupingBy(Route::flow));
        // 方案记录保留上次修订时的组织名。新回执与本次持锁核对一致，使用组织当前的完整路径。
        var orgIds = settings.routes().stream().map(Route::orgId).filter(Objects::nonNull).collect(Collectors.toSet());
        var orgs = organizations.findByIds(orgIds);
        var installed = new ArrayList<Installed>();
        for (var plan : plans) {
            boolean restricted = FlowGraph.restricted(plan.model());
            check(restricted == settings.authorizations().contains(plan.code()), "流程 " + plan.code() + " 自动执行授权与核准意图不符");
            var current = publish(plan);
            var release = current.release();
            FlowPrivilegeService.requireAuthorized(release);
            boolean reused = plan.previousVersion() == plan.version();
            var details = new ArrayList<String>();
            String authorization = !restricted ? "无需自动执行授权" : reused ? "保留现有自动执行授权" : "已由目标管理员签发自动执行授权";
            details.add((reused ? "沿用" : "发布") + "流程「" + release.getName() + "」V" + current.version() + " · " + authorization);
            for (var route : routes.getOrDefault(plan.code(), List.of())) {
                String range = scope(route, orgs);
                details.add(activate(route, release) + range);
            }
            routes.remove(plan.code());
            installed.add(new Installed(plan.code(), current.version(), current.digest(), List.copyOf(details)));
        }
        check(routes.isEmpty(), "核准方案包含未安装的流程");
        return installed;
    }

    private DeliveryBaseline.Current publish(Plan plan) {
        var current = local.current(plan.code());
        check(current.version() == plan.previousVersion() && (current.design() == null) == (plan.previousVersion() == 0),
                "目标流程 " + plan.code() + " 已变化，请重新核对");
        if (plan.version() == current.version()) {
            // 沿用也必须用真实目录编译，不能因旧快照仍可读取就误用已经换版的单据或服务。
            var publication = privilege.publication(businesses.requireDesign(plan.business()), plan.model());
            check(FlowRules.read(plan.publication()).equals(FlowRules.read(publication)), "流程 " + plan.code() + " 的单据或服务依赖已变化");
        } else {
            var form = new DesignForm();
            if (current.design() != null) {
                form.setId(current.design().getId());
                form.setVersion(current.design().getVersion());
            }
            form.setCode(plan.code());
            form.setName(plan.name());
            form.setBusinessType(plan.business());
            form.setModel(plan.model());
            var design = writer.save(form);
            writer.publish(writer.preparePublication(new PublishForm(design.getId(), design.getVersion())));
            current = local.current(plan.code());
        }
        var release = current.release();
        check(release != null && current.version() == plan.version() && plan.name().equals(release.getName())
                && plan.business().equals(release.getBusinessType()) && FlowRules.read(plan.publication()).equals(FlowRules.read(release.getModel())),
                "流程 " + plan.code() + " 的实际发布结果与核准计划不符");
        return current;
    }

    private String activate(Route route, ReleaseEntity release) {
        var form = new BindingForm();
        form.setName(FlowRules.text(route.name(), "方案名称", 120));
        form.setDefinitionId(release.getDefinitionId());
        form.setReleaseId(release.getId());
        form.setOrgId(route.orgId());
        form.setIncludeChildren(route.includeChildren());
        form.setPriority(route.priority());
        form.setCondition(FlowRules.editableCondition(route.condition()));
        String target = "「" + form.getName() + "」" + release.getCode() + " V" + release.getPublishedVersion();
        String result = "新建并启用 " + target;
        if (route.bindingId() != null) {
            var previous = DesignService.require(bindings.selectById(route.bindingId()));
            expected(previous.getVersion(), route.bindingVersion());
            check(release.getBusinessType().equals(previous.getBusinessType()), "待切换方案不属于本单据");
            if (previous.getReleaseId().equals(release.getId()) && ReviewRoutes.unchanged(previous, route)) {
                if (previous.getEnabled()) {
                    return "保持启用 " + target;
                }
                writer.enable(new BindingEnableForm(previous.getId(), previous.getVersion(), true));
                return "启用 " + target;
            }
            result = "切换并启用「" + previous.getName() + "」V" + previous.getPublishedVersion() + " → " + target;
            // 保留与手工操作相同的每次修订和历史，外部事务只能看到切换前或切换后的整套方案。
            if (previous.getEnabled()) {
                previous = writer.enable(new BindingEnableForm(previous.getId(), previous.getVersion(), false));
            }
            form.setId(previous.getId());
            form.setVersion(previous.getVersion());
        }
        var binding = writer.saveBinding(form).item();
        writer.enable(new BindingEnableForm(binding.getId(), binding.getVersion(), true));
        return result;
    }

    private static String scope(Route route, Map<Long, OrgReference> orgs) {
        String organization = "全部组织";
        if (route.orgId() != null) {
            var org = orgs.get(route.orgId());
            check(org != null && org.enabled() && !org.archived(), "适用组织已变化，请重新核对");
            organization = org.namePath() + (route.includeChildren() ? "及下级组织" : "本级");
        }
        return " · " + organization + " · 优先级 " + route.priority()
                + (route.condition() == null || route.condition().isBlank() ? " · 不限条件" : " · 有启动条件");
    }
}
