package sm.domain.sys.development.appsolution.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.domain.sys.development.billconversion.constant.BillConversionPermission;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.constant.BillObjectPermission;
import sm.domain.sys.development.billdesign.contract.BillPublicationImpact;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.workflow.WorkflowDelivery;

/** 独立发布与协同发布都核对运行中的依赖，审批切换只能通过应用方案的审核安装入口。 */
@Component
@RequiredArgsConstructor
class PublicationImpact implements BillPublicationImpact {
    private final ConversionDelivery rules;
    private final ReportDelivery reports;
    private final sm.domain.sys.development.billprint.contract.PrintDelivery prints;
    private final ObjectProvider<WorkflowDelivery> workflows;

    @Override
    public List<String> issues(String objectKey) {
        var findings = new ArrayList<>(issues(Set.of(objectKey), Set.of(), Set.of(), Set.of()));
        if (!prints.affected(Set.of(objectKey)).isEmpty()) {
            findings.add("请在协同发布中一并重绑启用的打印模板");
        }
        return List.copyOf(findings);
    }

    List<String> issues(Set<String> changed, Collection<String> includedRules, Collection<String> includedReports, Set<String> changedRules) {
        var findings = new ArrayList<String>();
        var affected = new TreeSet<>(changedRules);
        if (!changed.isEmpty()) {
            var conversions = new TreeSet<>(rules.affected(changed));
            affected.addAll(conversions);
            conversions.removeAll(includedRules);
            if (!conversions.isEmpty()) {
                boolean visible = StpUtil.hasPermission(BillObjectPermission.LIST) && StpUtil.hasPermission(BillConversionPermission.LIST_PAGE)
                        && StpUtil.hasPermission(BillConversionPermission.DETAIL);
                findings.add("请在协同发布中一并重绑转换规则" + (visible ? "：" + String.join("、", conversions) : ""));
            }
            var pages = new TreeSet<>(reports.affected(changed));
            pages.removeAll(includedReports);
            if (!pages.isEmpty()) {
                boolean visible = StpUtil.hasPermission(WorkspacePermission.REPORT_CATALOG) && StpUtil.hasPermission(WorkspacePermission.REPORT);
                findings.add("请在协同发布中一并重绑报表" + (visible ? "：" + String.join("、", pages) : ""));
            }
        }
        // 计划会长期保留。方案名称与组织范围只在有权访问的审批管理中展示，权限不足仍须阻断。
        var provider = workflows.getIfAvailable();
        if (provider != null && !provider.impacts(changed, affected).isEmpty()) {
            findings.add("本次换版涉及生效的审批方案，请在审批管理核对，或通过已核准的应用方案切换");
        }
        return List.copyOf(findings);
    }
}
