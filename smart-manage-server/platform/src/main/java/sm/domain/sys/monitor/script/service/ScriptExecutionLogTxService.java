package sm.domain.sys.monitor.script.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.monitor.script.mapper.ScriptLogMapper;
import sm.domain.sys.monitor.script.model.entity.ScriptLogEntity;
import sm.domain.sys.monitor.script.model.vo.ScriptResultVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class ScriptExecutionLogTxService {
    private final ScriptLogMapper mapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    void register(ScriptLogEntity entity) {
        // 调用方已持有集群执行锁，在线日志跨分区按请求标识查重。
        if (mapper.exists(new LambdaQueryWrapper<ScriptLogEntity>().eq(ScriptLogEntity::getRequestId, entity.getRequestId()))) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "该请求已受理，请核对执行记录");
        }
        if (mapper.insert(entity) != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "脚本执行审计写入失败");
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    void complete(ScriptLogEntity pending, ScriptResultVO result) {
        int affected = mapper.update(null, new LambdaUpdateWrapper<ScriptLogEntity>()
                .eq(ScriptLogEntity::getId, pending.getId())
                .eq(ScriptLogEntity::getCreateTime, pending.getCreateTime())
                .eq(ScriptLogEntity::getExecuteStatus, "PENDING")
                .set(ScriptLogEntity::getExecuteStatus, result.getStatus())
                .set(ScriptLogEntity::getTransactionResult, result.getTransactionResult())
                .set(ScriptLogEntity::getExecuteDuration, result.getExecuteDuration())
                .set(ScriptLogEntity::getOutput, auditText(result.getOutput()))
                .set(ScriptLogEntity::getTruncated, result.getTruncated())
                .set(ScriptLogEntity::getErrorMessage, auditText(result.getErrorMessage())));
        if (affected != 1) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "脚本执行审计更新失败");
        }
    }

    // PostgreSQL text 无法存储 NUL。保留响应原值，仅在审计副本中将其转为可见标记。
    private String auditText(String value) {
        return value == null ? null : value.replace('\0', '␀');
    }
}
