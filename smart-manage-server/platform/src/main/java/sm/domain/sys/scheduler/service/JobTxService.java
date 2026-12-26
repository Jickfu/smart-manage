package sm.domain.sys.scheduler.service;

import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.scheduler.constant.JobStatus;
import sm.domain.sys.scheduler.mapper.JobMapper;
import sm.domain.sys.scheduler.model.entity.JobEntity;
import sm.domain.sys.scheduler.model.form.JobCommandForm;
import sm.domain.sys.scheduler.model.form.JobSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 定时任务数据库事务服务；Quartz 同步由公开 Service 在事务提交后执行。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class JobTxService {

    private final JobMapper mapper;
    private final AppReferenceService appReferenceService;
    private final JobDefinitionValidator definitionValidator;

    public Long save(JobSaveForm form) {
        String number = form.getNumber().trim();
        String jobName = form.getJobName().trim();
        if (form.getAppId() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "所属应用不能为空");
        }
        appReferenceService.require(form.getAppId());
        String jobClassName = form.getJobClassName().trim();
        String mutexKey = form.getMutexKey() == null || form.getMutexKey().isBlank()
                ? null
                : form.getMutexKey().trim();
        JobEntity entity;
        if (form.getId() == null) {
            entity = new JobEntity();
            entity.setNumber(number);
        } else {
            entity = mapper.selectById(form.getId());
            if (entity == null) {
                throw new BizException(ResultEnum.NOT_FOUND, "任务不存在");
            }
            requireVersion(entity, form.getVersion());
            if (Boolean.TRUE.equals(entity.getIsSystem())) {
                requireSystemIdentity(entity, number, jobName, form.getAppId(), jobClassName, mutexKey);
            }
        }

        requireUnique(form.getId(), number);
        entity.setNumber(number);
        entity.setJobName(jobName);
        entity.setAppId(form.getAppId());
        entity.setJobClassName(jobClassName);
        entity.setCronExpression(form.getCronExpression().trim());
        entity.setJobData(form.getJobData());
        entity.setMutexKey(mutexKey);
        // 状态只允许通过暂停/恢复命令改变；新增任务必须先以暂停状态完成配置。
        if (form.getId() == null) {
            entity.setStatus(JobStatus.PAUSED.name());
        }
        entity.setDescription(form.getDescription());

        if (form.getId() == null) {
            if (mapper.insert(entity) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "新增任务失败");
            }
        } else if (mapper.updateById(entity) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任务已被其他用户修改");
        }
        return entity.getId();
    }

    public void deleteById(Long id, Integer version) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "任务ID不能为空");
        }
        // 先锁定定义，避免清理摘要后并发触发又写入新摘要。
        JobEntity entity = mapper.selectForDelete(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "任务不存在");
        }
        if (Boolean.TRUE.equals(entity.getIsSystem())) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "系统内置任务不可删除");
        }
        requireVersion(entity, version);
        // 执行实例是审计记录，删除任务定义时必须保留。
        mapper.deleteRuntime(id);
        int deleted = mapper.delete(new LambdaQueryWrapper<JobEntity>()
                .eq(JobEntity::getId, id)
                .eq(JobEntity::getVersion, version));
        if (deleted != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任务已被其他用户删除");
        }
    }

    public void pause(java.util.List<JobCommandForm> jobs) {
        jobs.forEach(job -> updateStatus(
                job.getId(), job.getVersion(), JobStatus.ENABLED, JobStatus.PAUSED));
    }

    public void resume(java.util.List<JobCommandForm> jobs) {
        jobs.forEach(job -> updateStatus(
                job.getId(), job.getVersion(), JobStatus.PAUSED, JobStatus.ENABLED));
    }

    private void updateStatus(Long id, Integer version, JobStatus currentStatus, JobStatus targetStatus) {
        JobEntity entity = mapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "任务不存在");
        }
        requireVersion(entity, version);
        if (!currentStatus.name().equals(entity.getStatus())) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR, "当前任务状态不允许执行该操作");
        }
        if (targetStatus == JobStatus.ENABLED) {
            definitionValidator.validate(entity.getCronExpression(), entity.getJobClassName(), entity.getJobData());
        }
        int updated = mapper.update(null, new LambdaUpdateWrapper<JobEntity>()
                .eq(JobEntity::getId, id)
                .eq(JobEntity::getVersion, version)
                .eq(JobEntity::getStatus, currentStatus.name())
                .set(JobEntity::getStatus, targetStatus.name())
                .set(JobEntity::getVersion, version + 1));
        if (updated != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任务状态或版本已发生变化，请刷新后重试");
        }
    }

    private void requireUnique(Long id, String number) {
        Long numberCount = mapper.selectCount(new LambdaQueryWrapper<JobEntity>()
                .eq(JobEntity::getNumber, number)
                .ne(id != null, JobEntity::getId, id));
        if (numberCount > 0) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "任务编码已存在");
        }
    }

    private void requireSystemIdentity(JobEntity entity, String number, String jobName, Long appId,
            String jobClassName, String mutexKey) {
        if (!Objects.equals(entity.getNumber(), number)
                || !Objects.equals(entity.getJobName(), jobName)
                || !Objects.equals(entity.getAppId(), appId)
                || !Objects.equals(entity.getJobClassName(), jobClassName)
                || !Objects.equals(entity.getMutexKey(), mutexKey)) {
            throw new BizException(ResultEnum.BILL_STATUS_ERROR,
                    "系统内置任务不可修改编码、名称、所属应用、执行类或互斥键");
        }
    }

    private void requireVersion(JobEntity entity, Integer version) {
        if (version == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "修改任务时乐观锁版本号不能为空");
        }
        if (!java.util.Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "任务已被其他用户修改，请刷新后重试");
        }
    }
}
