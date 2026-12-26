package sm.domain.workflow.process.flow.service;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;

import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowBusiness;

import static sm.domain.workflow.process.flow.service.FlowRules.check;

/** 脚本、跨单据写入及变量消息模板必须由真实管理员审核，普通发布权限不能获得这项能力。 */
@Service
@AdministratorOnly
public class FlowPrivilegeService {
    static void requireAuthorized(ReleaseEntity release) {
        check(!FlowGraph.restricted(release.getModel()) || Boolean.TRUE.equals(release.getAutomationAuthorized()), "该版本的自动执行授权已收回，请联系管理员");
    }

    /** 同时检查原稿与新稿，移除脚本也必须经过管理员入口。 */
    public void reviewDraft(String model) {
        FlowGraph.validateStructure(model);
    }

    /** 只有通过管理员身份复核的发布操作可以签发版本执行授权。 */
    public void approvePublication(WorkflowBusiness provider, String model, ReleaseEntity release, Long actor) {
        new FlowGraph(provider, model);
        release.setAutomationAuthorized(true);
        release.setAuthorizationUserId(actor);
        release.setAuthorizationTime(LocalDateTime.now());
        release.setAuthorizationReason("管理员审核发布");
    }

    public void reviewRelease(WorkflowBusiness provider, ReleaseEntity release, boolean executing) {
        if (executing) {
            requireAuthorized(release);
        }
        new FlowGraph(provider, release.getModel());
    }
}
