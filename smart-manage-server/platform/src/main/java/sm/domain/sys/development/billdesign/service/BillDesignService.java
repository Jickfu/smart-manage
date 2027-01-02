package sm.domain.sys.development.billdesign.service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.exception.SaTokenException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.development.billdesign.model.vo.BillExecutionVO;
import sm.domain.sys.development.billdesign.model.vo.BillPublicationVO;
import sm.domain.sys.development.common.PluginActivity;
import sm.domain.sys.development.common.PublicationLimits;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillDesignService {
    private final BillDesignMapper mapper;
    private final BillExecutionMapper executions;
    private final CurrentUserContext currentUser;
    private final JsonMapper json;
    private final BillDefinitionCodec codec;
    private final BillDesignTxService tx;
    private final BillPlugins plugins;
    private final BillEvolutionStore store;

    public List<BillDesignVO> list() {
        return mapper.summaries().stream().map(item -> assemble(item, false)).toList();
    }

    public BillDesignVO detail(BillDesignForm request) {
        var model = mapper.find(request.objectKey());
        BillChecks.check(model != null, "设计稿不存在");
        return assemble(model, true);
    }

    public BillCatalogVO catalog() {
        return new BillCatalogVO(tx.apps(), plugins.catalog(), plugins.commands.catalog());
    }

    /** 工作台已按应用和版本过滤可读宿主。这里只返回本组织的执行元数据。 */
    public List<BillExecutionVO> recentExecutions(Map<String, Integer> versions) {
        if (versions.isEmpty()) {
            return List.of();
        }
        return executions.history(currentUser.getOrgId(), versions).stream()
                .map(item -> new BillExecutionVO(item.executionId(), item.objectKey(), item.publishedVersion(), item.commandKey(), item.handlerKey(), item.elapsedMicros(),
                        Arrays.asList(json.readValue(item.phases(), BillExecutionVO.Phase[].class)), item.outcome(), item.reason(),
                        item.createTime(), item.delivery(), item.attempts(), item.deliveryReason()))
                .toList();
    }

    public PluginActivity.Sample recentPlugin(PluginActivity.Host host, String binding) {
        return plugins.activity.recent(host, binding);
    }

    @BizLog(value = "保存单据设计", recordRequest = false, recordResponse = false)
    public BillDesignVO save(BillDesignForm request) {
        return assemble(tx.save(request), true);
    }

    public List<String> plan(BillDesignForm request) {
        return tx.plan(request);
    }

    public BillEvolution evolution(BillDesignForm request) {
        return tx.evolution(request);
    }

    public BillPublicationVO receipt(BillDesignForm request) {
        return store.receipt(request, false);
    }

    public List<BillPublicationVO> receipts(BillDesignForm request) {
        return store.receipts(request.objectKey());
    }

    @BizLog(value = "发布单据设计", recordRequest = false, recordResponse = false)
    public BillDesignVO publish(BillDesignForm request) {
        var attempt = new BillDesignTxService.Attempt();
        BillDesignEntity result;
        try {
            result = tx.publish(request, attempt);
        } catch (RuntimeException failure) {
            // 只有本次确认尚未执行且成功取得请求锁后才记录失败，重放和无效请求不覆盖原结果。
            boolean busy = failure instanceof CannotAcquireLockException;
            if (attempt.started) {
                String reason = switch (failure) {
                    case CannotAcquireLockException locked -> PublicationLimits.LOCK_MESSAGE;
                    case SaTokenException denied -> "回填权限已变化，请核对权限后重新预检";
                    case BizException rejected -> rejected.getMsg();
                    default -> "请检查数据库状态和锁占用后重新预检";
                };
                try {
                    tx.failure(request, attempt, reason);
                } catch (CannotAcquireLockException locked) {
                    throw new BizException(ResultEnum.DATA_CONFLICT, "暂时无法确认执行结果，请稍后按原请求号核对", locked);
                }
            }
            if (busy) {
                throw new BizException(ResultEnum.DATA_CONFLICT, PublicationLimits.LOCK_MESSAGE, failure);
            }
            throw failure;
        }
        return assemble(result, true);
    }

    BillDesignVO assemble(BillDesignEntity item, boolean detail) {
        BillDefinitionForm installed = null;
        if (detail && item.getPublishedVersion() > 0) {
            var release = mapper.release(item.getId(), item.getPublishedVersion());
            BillChecks.check(release != null, "已发布定义不存在，请核对发布记录");
            installed = codec.read(release);
        }
        var draft = detail ? codec.read(item.getDraft()) : null;
        return new BillDesignVO(item.getObjectKey(), item.getName(), item.getVersion(), item.getPublishedVersion(), draft, installed, detail ? store.visibleDraft(item.getId()) : List.of(), draft == null ? null : BillDefinitionCodec.version(draft));
    }
}
