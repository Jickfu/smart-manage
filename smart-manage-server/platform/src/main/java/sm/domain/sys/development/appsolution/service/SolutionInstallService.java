package sm.domain.sys.development.appsolution.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appsolution.model.form.SolutionCandidateInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionInstallForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionRunVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.appsolution.service.SolutionChecks.check;

/** 两种安装入口共用事务边界，失败登记必须等正式安装事务完成回滚。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class SolutionInstallService {
    private final SolutionArchive archive;
    private final SolutionCandidateMapper mapper;
    private final SolutionReviewer reviewer;
    private final SolutionInstallTxService tx;

    record Command(SolutionPackage bundle, String requestId, String planId, SolutionCandidateInstallForm candidate, boolean createApplication) {
        Command {
            check(bundle.manifest().hasFlows() == (candidate != null), "含流程的方案必须通过核准候选安装");
        }
    }

    @BizLog(value = "安装应用方案", recordRequest = false, recordResponse = false)
    public SolutionRunVO install(SolutionInstallForm request) {
        SolutionChecks.uuid(request.requestId());
        check(request.planId() != null && request.planId().matches("[a-f0-9]{64}"), "请先预检方案");
        var bundle = archive.read(request.content());
        // 即使伪造计划摘要也不能写入流程包，包括执行记录和目标草稿。
        check(!bundle.manifest().hasFlows(), "含流程的方案在此仅支持预检，请通过已核准的候选安装");
        return execute(new Command(bundle, request.requestId(), request.planId(), null, Boolean.TRUE.equals(request.createApplication())));
    }

    @BizLog(value = "安装应用方案并切换审批", recordRequest = false, recordResponse = false)
    public SolutionRunVO installCandidate(SolutionCandidateInstallForm request) {
        SolutionChecks.uuid(request.requestId());
        check(request.id() != null && request.version() != null && request.reviewId() != null && request.reviewId().matches("[a-f0-9]{64}"), "请选择已核准的候选和版本");
        // 制品不可替换，可在事务前解析。状态及审核依据在请求查重后持锁核对，允许原请求在安装完成后重试。
        var entity = mapper.selectById(request.id());
        check(entity != null, "方案候选不存在");
        var bundle = reviewer.unpack(entity.getContent());
        String planId = SolutionArchive.hash("candidate/" + request.id() + "/" + request.version() + "/" + request.reviewId());
        return execute(new Command(bundle, request.requestId(), planId, request, false));
    }

    private SolutionRunVO execute(Command command) {
        var attempt = new PublicationAttempt<SolutionStepVO>();
        return attempt.execute(command.requestId(), () -> tx.install(command, attempt), reason -> tx.failure(command, attempt, reason));
    }
}
