package sm.domain.sys.monitor.script.service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.UnexpectedRollbackException;

import sm.domain.sys.base.sysparam.model.BuiltinIntegerParameter;
import sm.domain.sys.base.sysparam.service.SysParamService;
import sm.domain.sys.monitor.common.util.LogQueryValidator;
import sm.domain.sys.monitor.script.converter.ScriptConverter;
import sm.domain.sys.monitor.script.mapper.ScriptLogMapper;
import sm.domain.sys.monitor.script.mapper.ScriptMapper;
import sm.domain.sys.monitor.script.model.entity.ScriptEntity;
import sm.domain.sys.monitor.script.model.entity.ScriptLogEntity;
import sm.domain.sys.monitor.script.model.form.ScriptDeleteForm;
import sm.domain.sys.monitor.script.model.form.ScriptExecuteForm;
import sm.domain.sys.monitor.script.model.form.ScriptListForm;
import sm.domain.sys.monitor.script.model.form.ScriptLogListForm;
import sm.domain.sys.monitor.script.model.form.ScriptSaveForm;
import sm.domain.sys.monitor.script.model.vo.ScriptApiServiceVO;
import sm.domain.sys.monitor.script.model.vo.ScriptDetailVO;
import sm.domain.sys.monitor.script.model.vo.ScriptListVO;
import sm.domain.sys.monitor.script.model.vo.ScriptLogDetailVO;
import sm.domain.sys.monitor.script.model.vo.ScriptLogListVO;
import sm.domain.sys.monitor.script.model.vo.ScriptResultVO;
import sm.system.aop.log.BizLog;
import sm.system.concurrent.DistributedMutex;
import sm.system.concurrent.DistributedMutexBusyException;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;
import sm.system.time.BusinessTime;
import sm.system.web.ClientIpResolver;

/** 脚本控制台与脚本管理的唯一公开业务入口。 */
@Service
@Slf4j
@AdministratorOnly
@RequiredArgsConstructor
public class ScriptService {
    private static final Set<String> STATUSES = Set.of("PENDING", "SUCCESS", "ERROR", "TIMEOUT");
    private static final Set<String> TRANSACTION_MODES = Set.of("ATOMIC", "NON_ATOMIC");
    private static final Map<String, ListQueryUtil.Field<ScriptEntity>> SCRIPT_LIST_FIELDS = Map.of(
            "number", ListQueryUtil.string(ScriptEntity::getNumber, true),
            "name", ListQueryUtil.string(ScriptEntity::getName, true),
            "description", ListQueryUtil.string(ScriptEntity::getDescription, false),
            "createTime", ListQueryUtil.dateTime(ScriptEntity::getCreateTime, true),
            "updateTime", ListQueryUtil.dateTime(ScriptEntity::getUpdateTime, true));
    private static final Map<String, ListQueryUtil.Field<ScriptLogEntity>> LOG_LIST_FIELDS = Map.ofEntries(
            Map.entry("id", ListQueryUtil.number(ScriptLogEntity::getId, true)),
            Map.entry("requestId", ListQueryUtil.string(ScriptLogEntity::getRequestId, false)),
            Map.entry("scriptName", ListQueryUtil.string(ScriptLogEntity::getScriptName, false)),
            Map.entry("executeStatus", ListQueryUtil.enumeration(ScriptLogEntity::getExecuteStatus, false)),
            Map.entry("transactionMode", ListQueryUtil.enumeration(ScriptLogEntity::getTransactionMode, false)),
            Map.entry("transactionResult", ListQueryUtil.enumeration(ScriptLogEntity::getTransactionResult, false)),
            Map.entry("executeDuration", ListQueryUtil.number(ScriptLogEntity::getExecuteDuration, true)),
            Map.entry("createName", ListQueryUtil.string(ScriptLogEntity::getCreateName, false)),
            Map.entry("createIp", ListQueryUtil.string(ScriptLogEntity::getCreateIp, false)),
            Map.entry("createTime", ListQueryUtil.dateTime(ScriptLogEntity::getCreateTime, true)));

    private final ScriptMapper scriptMapper;
    private final ScriptLogMapper scriptLogMapper;
    private final ScriptTxService scriptTxService;
    private final ScriptExecutionTxService executionTxService;
    private final ScriptExecutionLogTxService executionLogTxService;
    private final ScriptExecutor scriptExecutor;
    private final ScriptServiceCatalog serviceCatalog;
    private final ScriptConverter converter;
    private final CurrentUserContext currentUserContext;
    private final SysParamService sysParamService;
    private final ClientIpResolver clientIpResolver;
    private final DistributedMutex distributedMutex;

    @BizLog(value = "执行脚本", recordRequest = false, recordResponse = false)
    public ScriptResultVO execute(ScriptExecuteForm form) {
        String content = form.getContent().trim();
        ScriptExecutionConfig config = resolveExecutionConfig(content, form.getTransactionMode());
        ScriptEntity savedScript = form.getScriptId() == null ? null : requireScript(form.getScriptId());
        // 互斥必须包住 Spring 事务代理返回和完成审计，不能在 JavaScript 求值后立即解锁。
        try (DistributedMutex.LockHandle ignored = distributedMutex.acquire("script-console", "global")) {
            ScriptLogEntity pending = createLog(form, content, savedScript);
            executionLogTxService.register(pending);
            ScriptResultVO result;
            try {
                result = "ATOMIC".equals(config.transactionMode())
                        ? executeAtomic(config, content)
                        : toResult(scriptExecutor.execute(config, content), "NOT_APPLICABLE");
            } catch (RuntimeException exception) {
                // 引擎初始化或事务基础设施异常时也保留请求，不能假定业务已回滚。
                log.error("脚本执行异常，需核实数据。请求标识 {}，异常类型 {}", form.getRequestId(), exception.getClass().getName());
                result = toResult(new ScriptExecutionOutcome("ERROR", "", "执行异常，请先核实业务数据", 0, false),
                        "ATOMIC".equals(config.transactionMode()) ? "UNKNOWN" : "NOT_APPLICABLE");
            }
            result.setRequestId(form.getRequestId());
            try {
                executionLogTxService.complete(pending, result);
            } catch (RuntimeException exception) {
                // 已知业务结果不可被审计异常覆盖，日志严禁携带 SQL 参数、脚本正文与输出。
                log.error("脚本执行审计更新失败，请求标识 {}，执行状态 {}，事务结果 {}，异常类型 {}",
                        form.getRequestId(), result.getStatus(), result.getTransactionResult(), exception.getClass().getName());
                result.setAuditFailed(true);
            }
            return result;
        } catch (DistributedMutexBusyException exception) {
            throw new BizException(ResultEnum.REQUEST_LIMIT, "已有脚本正在执行，请稍后再操作");
        }
    }

    public PageData<ScriptListVO> listPage(ScriptListForm form) {
        LambdaQueryWrapper<ScriptEntity> query = new LambdaQueryWrapper<>();
        // 列表和控制台选择器只读取脚本摘要，正文可达百万字符。
        query.select(ScriptEntity::getId, ScriptEntity::getNumber, ScriptEntity::getName, ScriptEntity::getDescription,
                ScriptEntity::getVersion, ScriptEntity::getCreateTime, ScriptEntity::getUpdateTime);
        if (StrUtil.isNotBlank(form.getKeyword())) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword());
            query.and(wrapper -> wrapper.like(ScriptEntity::getNumber, keyword)
                    .or().like(ScriptEntity::getName, keyword));
        }
        ListQueryUtil.apply(query, form, SCRIPT_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            query.orderByDesc(ScriptEntity::getUpdateTime);
        }
        if (!ListQueryUtil.isSortedBy(form, "id")) {
            query.orderByDesc(ScriptEntity::getId);
        }
        Page<ScriptEntity> page = scriptMapper.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query);
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(),
                page.getRecords().stream().map(converter::toListVO).toList());
    }

    public ScriptDetailVO detail(Long id) {
        return converter.toDetailVO(requireScript(id));
    }

    public ScriptDetailVO createNewData() {
        ScriptDetailVO result = new ScriptDetailVO();
        result.setContent("console.log('Hello Smart Manage');\nreturn { success: true };");
        return result;
    }

    public List<ScriptApiServiceVO> apiMetadata() {
        return serviceCatalog.metadata();
    }

    @BizLog(value = "保存脚本", recordRequest = false)
    public Long save(ScriptSaveForm form) {
        validateSourceLength(form.getContent());
        return scriptTxService.save(form);
    }

    @BizLog("删除脚本")
    public void delete(ScriptDeleteForm form) {
        scriptTxService.delete(form);
    }

    public PageData<ScriptLogListVO> logListPage(ScriptLogListForm form) {
        validateLogForm(form);
        String keyword = StrUtil.isBlank(form.getKeyword()) ? null : ListQueryUtil.escapeLike(form.getKeyword());
        LambdaQueryWrapper<ScriptLogEntity> query = new LambdaQueryWrapper<>();
        // 源码、输出和错误正文仅在详情加载。
        query.select(ScriptLogEntity::getId, ScriptLogEntity::getRequestId, ScriptLogEntity::getTruncated,
                ScriptLogEntity::getScriptId, ScriptLogEntity::getScriptName,
                ScriptLogEntity::getTransactionMode, ScriptLogEntity::getExecuteStatus,
                ScriptLogEntity::getExecuteDuration, ScriptLogEntity::getTransactionResult,
                ScriptLogEntity::getCreateName, ScriptLogEntity::getCreateIp, ScriptLogEntity::getCreateTime)
                .eq(StrUtil.isNotBlank(form.getRequestId()), ScriptLogEntity::getRequestId, form.getRequestId())
                .and(keyword != null, wrapper -> wrapper
                        .like(ScriptLogEntity::getScriptName, keyword)
                        .or().like(ScriptLogEntity::getScriptContent, keyword))
                .eq(StrUtil.isNotBlank(form.getStatus()), ScriptLogEntity::getExecuteStatus, form.getStatus())
                .eq(StrUtil.isNotBlank(form.getTransactionMode()), ScriptLogEntity::getTransactionMode,
                        form.getTransactionMode())
                .ge(form.getStartTime() != null, ScriptLogEntity::getCreateTime, form.getStartTime())
                .lt(form.getEndTime() != null, ScriptLogEntity::getCreateTime, LogQueryValidator.exclusiveEnd(form.getEndTime()));
        ListQueryUtil.apply(query, form, LOG_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            query.orderByDesc(ScriptLogEntity::getId);
        } else if (!ListQueryUtil.isSortedBy(form, "id")) {
            query.orderByDesc(ScriptLogEntity::getId);
        }
        Page<ScriptLogEntity> page = scriptLogMapper.selectPage(
                new Page<>(form.getPageNum(), form.getPageSize()), query);
        List<ScriptLogListVO> records = page.getRecords().stream().map(converter::toLogListVO).toList();
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), records);
    }

    public ScriptLogDetailVO logDetail(Long id, LocalDateTime createTime) {
        LocalDateTime second = LogQueryValidator.requireDetailSecond(id, createTime);
        ScriptLogEntity entity = scriptLogMapper.selectOne(new LambdaQueryWrapper<ScriptLogEntity>()
                .eq(ScriptLogEntity::getId, id)
                .ge(ScriptLogEntity::getCreateTime, second)
                .lt(ScriptLogEntity::getCreateTime, second.plusSeconds(1)));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "脚本执行日志不存在");
        }
        return converter.toLogDetailVO(entity);
    }

    private ScriptExecutionConfig resolveExecutionConfig(String content, String requestedMode) {
        if (content.isBlank()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "脚本内容不能为空");
        }
        validateSourceLength(content);
        String mode = requestedMode == null ? "ATOMIC" : requestedMode;
        if (!TRANSACTION_MODES.contains(mode)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "脚本事务模式不合法");
        }
        return new ScriptExecutionConfig(mode,
                BuiltinIntegerParameter.SCRIPT_TIMEOUT.read(sysParamService::getInt),
                BuiltinIntegerParameter.SCRIPT_MAX_OUTPUT.read(sysParamService::getInt));
    }

    private void validateSourceLength(String content) {
        int maxLength = BuiltinIntegerParameter.SCRIPT_MAX_SOURCE.read(sysParamService::getInt);
        if (content.length() > maxLength) {
            throw new BizException(ResultEnum.PARAM_ERROR, "脚本内容不能超过 " + maxLength + " 个字符");
        }
    }

    private ScriptEntity requireScript(Long id) {
        ScriptEntity entity = scriptMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "脚本不存在");
        }
        return entity;
    }

    private ScriptResultVO executeAtomic(ScriptExecutionConfig config, String content) {
        Instant start = Instant.now();
        var committed = new AtomicReference<ScriptExecutionOutcome>();
        try {
            return toResult(executionTxService.execute(config, content, committed::set), "COMMITTED");
        } catch (ScriptExecutionFailure failure) {
            return toResult(failure.getOutcome(), "ROLLED_BACK");
        } catch (RuntimeException exception) {
            ScriptExecutionOutcome outcome = committed.get();
            if (outcome != null) {
                // 业务已经提交，不能把同步失败当成可安全重跑的回滚，也不能漏掉专用审计。
                String detail = exception instanceof BizException business ? business.getMessage() : "请检查提交后的操作";
                String message = "脚本事务已提交，后续操作失败，请勿直接重试。" + detail;
                return toResult(new ScriptExecutionOutcome("ERROR", outcome.output(), message,
                        outcome.executeDuration(), outcome.truncated()), "COMMITTED");
            }
            if (!(exception instanceof TransactionException || exception instanceof DataAccessException)) {
                throw exception;
            }
            // 事务代理在方法返回后才提交。除明确回滚外，不能据提交异常推断数据库最终状态。
            boolean rolledBack = exception instanceof UnexpectedRollbackException;
            String message = rolledBack ? "脚本事务已回滚，请检查服务调用" : "脚本事务结果未知，请核实数据后再操作";
            int duration = Math.toIntExact(Duration.between(start, Instant.now()).toMillis());
            return toResult(new ScriptExecutionOutcome("ERROR", "", message, duration, false),
                    rolledBack ? "ROLLED_BACK" : "UNKNOWN");
        }
    }

    private ScriptResultVO toResult(ScriptExecutionOutcome outcome, String transactionResult) {
        ScriptResultVO result = new ScriptResultVO();
        result.setStatus(outcome.status());
        result.setOutput(outcome.output());
        result.setErrorMessage(outcome.errorMessage());
        result.setExecuteDuration(outcome.executeDuration());
        result.setTruncated(outcome.truncated());
        result.setTransactionResult(transactionResult);
        return result;
    }

    private ScriptLogEntity createLog(ScriptExecuteForm form, String content, ScriptEntity savedScript) {
        ScriptLogEntity log = new ScriptLogEntity();
        log.setScriptId(form.getScriptId());
        log.setScriptName(savedScript == null ? null : savedScript.getName());
        log.setScriptContent(content);
        log.setTransactionMode(form.getTransactionMode() == null ? "ATOMIC" : form.getTransactionMode());
        log.setRequestId(form.getRequestId());
        log.setCreateTime(LocalDateTime.now(BusinessTime.ZONE).withNano(0));
        log.setExecuteStatus("PENDING");
        log.setTransactionResult("ATOMIC".equals(log.getTransactionMode()) ? "UNKNOWN" : "NOT_APPLICABLE");
        log.setCreateName(currentUserContext.getUsernameOrDefault("未知"));
        try {
            log.setCreateIp(clientIpResolver.resolveCurrentRequest());
        } catch (RuntimeException ignored) {
            log.setCreateIp(null);
        }
        return log;
    }

    private void validateLogForm(ScriptLogListForm form) {
        LogQueryValidator.validateTimeRange(form.getStartTime(), form.getEndTime());
        if (StrUtil.isNotBlank(form.getStatus()) && !STATUSES.contains(form.getStatus())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "执行状态不合法");
        }
        if (StrUtil.isNotBlank(form.getTransactionMode())
                && !TRANSACTION_MODES.contains(form.getTransactionMode())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "事务模式不合法");
        }
    }
}
