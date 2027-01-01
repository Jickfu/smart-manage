package sm.domain.sys.development.appsolution.service;

import java.util.List;

import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.stp.StpUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.appsolution.model.form.ApplicationReleaseForm;
import sm.domain.sys.development.appsolution.model.vo.ApplicationReleaseVO;
import sm.domain.sys.development.appworkspace.constant.WorkspacePermission;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@Slf4j
@RequiredArgsConstructor
public class ApplicationReleaseService {
    private final ReleasePlanStore store;
    private final ReleaseCatalog resources;
    private final ApplicationReleaseTxService tx;

    public ApplicationReleaseVO.Catalog catalog(ApplicationReleaseForm.Catalog form) {
        ReleaseAccess.read();
        return resources.load(form.application(), form.mode()).catalog();
    }

    public List<ApplicationReleaseVO.Summary> list(ApplicationReleaseForm.ListPlans form) {
        ReleaseAccess.read();
        return store.list(form.application());
    }

    public ApplicationReleaseVO open(ApplicationReleaseForm.Open form) {
        ReleaseAccess.read();
        return store.get(form.id(), false).view();
    }

    @BizLog(value = "暂存应用发布计划", recordRequest = false, recordResponse = false)
    public ApplicationReleaseVO save(ApplicationReleaseForm form) {
        ReleaseAccess.read();
        return tx.save(form);
    }

    @BizLog(value = "预检应用发布计划", recordRequest = false, recordResponse = false)
    public ApplicationReleaseVO check(ApplicationReleaseForm.Check form) {
        ReleaseAccess.read();
        return tx.inspect(form);
    }

    @BizLog(value = "执行应用发布计划", recordRequest = false, recordResponse = false)
    public ApplicationReleaseVO execute(ApplicationReleaseForm.Execute form) {
        ReleaseAccess.read();
        StpUtil.checkPermission(WorkspacePermission.EXECUTE_RELEASE);
        SolutionChecks.uuid(form.requestId());
        try {
            return tx.execute(form);
        } catch (BizException failure) {
            return tx.failure(form, failure.getMsg());
        } catch (SaTokenException denied) {
            // 参与方的鉴权失败仍由统一异常处理返回，不能伪装成执行结果。
            throw denied;
        } catch (RuntimeException failure) {
            log.error("应用发布写入失败，请求 {}，类型 {}", form.requestId(), failure.getClass().getName());
            return tx.failure(form, "发布未完成，请核对应用日志及数据库状态后重新预检");
        }
    }
}
