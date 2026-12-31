package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 脚本、跨单据写入及变量消息模板必须由真实管理员审核，普通发布权限不能获得这项能力。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class FlowPrivilegeService {
    private final BusinessDirectory businesses;
    private final FeaturePathReader features;

    static void requireAuthorized(ReleaseEntity release) {
        check(!FlowGraph.restricted(release.getModel()) || Boolean.TRUE.equals(release.getAutomationAuthorized()), "该版本的自动执行授权已收回，请联系管理员");
    }

    /** 同时检查原稿与新稿，移除脚本也必须经过管理员入口。 */
    public void reviewDraft(String model) {
        FlowGraph.validateStructure(model);
    }

    /** 重用已有发布版时也要按真实目录检查外部服务，校验本身不签发授权。 */
    public String publication(WorkflowBusiness provider, String model) {
        var graph = FlowGraph.forPublication(provider, model, businesses::require);
        // 来源在首次保存时已绑定。新版本引用的外部服务须逐项锁定功能可见性，直到发布提交。
        for (String featureKey : graph.externalServiceFeatures(provider)) {
            check(features.lockVisibleFeature(featureKey), "业务服务所属功能已隐藏，请重新选择");
        }
        return graph.publication();
    }

    /** 只有通过管理员身份复核的发布操作可以签发版本执行授权。 */
    public void approvePublication(WorkflowBusiness provider, String model, ReleaseEntity release, Long actor) {
        release.setModel(publication(provider, model));
        release.setAutomationAuthorized(true);
        release.setAuthorizationUserId(actor);
        release.setAuthorizationTime(LocalDateTime.now());
        release.setAuthorizationReason("管理员审核发布");
    }

    public FlowGraph reviewRelease(WorkflowBusiness provider, ReleaseEntity release, boolean executing) {
        if (executing) {
            requireAuthorized(release);
        }
        return FlowGraph.released(provider, release.getModel(), businesses::require);
    }
}
