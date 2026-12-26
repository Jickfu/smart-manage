package sm.domain.sys.scheduler.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import sm.domain.sys.scheduler.constant.JobExecutionStatus;
import sm.domain.sys.scheduler.converter.JobLogConverter;
import sm.domain.sys.scheduler.mapper.JobLogMapper;
import sm.domain.sys.scheduler.model.entity.JobLogEntity;
import sm.domain.sys.scheduler.model.form.JobLogListForm;
import sm.domain.sys.scheduler.model.vo.JobLogDetailVO;
import sm.domain.sys.scheduler.model.vo.JobLogListVO;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/**
 * 执行实例/执行日志 Service
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class JobLogService {
    private static final Map<String, ListQueryUtil.Field<JobLogEntity>> LIST_FIELDS = Map.ofEntries(
            Map.entry("id", ListQueryUtil.number(JobLogEntity::getId, false)),
            Map.entry("jobName", ListQueryUtil.string(JobLogEntity::getJobName, false)),
            Map.entry("appName", ListQueryUtil.string(JobLogEntity::getAppName, false)),
            Map.entry("domainName", ListQueryUtil.string(JobLogEntity::getDomainName, false)),
            Map.entry("status", ListQueryUtil.enumeration(JobLogEntity::getStatus, true)),
            Map.entry("startTime", ListQueryUtil.dateTime(JobLogEntity::getStartTime, true)),
            Map.entry("endTime", ListQueryUtil.dateTime(JobLogEntity::getEndTime, true)),
            Map.entry("durationMs", ListQueryUtil.number(JobLogEntity::getDurationMs, true)),
            Map.entry("traceId", ListQueryUtil.string(JobLogEntity::getTraceId, false)),
            Map.entry("errorMessage", ListQueryUtil.string(JobLogEntity::getErrorMessage, false)));

    private final JobLogMapper mapper;
    private final JobLogConverter converter;

    public PageData<JobLogListVO> listPage(JobLogListForm form) {
        LambdaQueryWrapper<JobLogEntity> qw = new LambdaQueryWrapper<JobLogEntity>();
        qw.select(JobLogEntity::getId, JobLogEntity::getJobId, JobLogEntity::getJobName,
                JobLogEntity::getDomainId, JobLogEntity::getDomainName, JobLogEntity::getAppId, JobLogEntity::getAppName, JobLogEntity::getStartTime, JobLogEntity::getEndTime,
                JobLogEntity::getDurationMs, JobLogEntity::getStatus, JobLogEntity::getErrorMessage,
                JobLogEntity::getTraceId, JobLogEntity::getCreateTime);
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            qw.like(JobLogEntity::getJobName, ListQueryUtil.escapeLike(form.getKeyword().trim()));
        }
        if (form.getStatus() != null && !form.getStatus().isBlank()) {
            JobExecutionStatus.require(form.getStatus());
            qw.eq(JobLogEntity::getStatus, form.getStatus());
        }
        // 导航使用当前业务目录；应用改属后，旧记录仍按执行时保存的应用 ID 归入同一应用。
        if (form.getAppId() != null) {
            qw.eq(JobLogEntity::getAppId, form.getAppId());
        } else if (form.getDomainId() != null) {
            qw.apply("app_id IN (SELECT id FROM t_sys_app WHERE domain_id = {0})", form.getDomainId());
        }
        if (form.getJobId() != null) {
            qw.eq(JobLogEntity::getJobId, form.getJobId());
        }
        ListQueryUtil.apply(qw, form, LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            qw.orderByDesc(JobLogEntity::getStartTime);
        }
        if (!ListQueryUtil.isSortedBy(form, "id")) {
            qw.orderByDesc(JobLogEntity::getId);
        }

        Page<JobLogEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        Page<JobLogEntity> result = mapper.selectPage(page, qw);
        List<JobLogListVO> vos = result.getRecords().stream().map(converter::toListVO).toList();
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), vos);
    }

    public List<JobLogListVO> running() {
        LambdaQueryWrapper<JobLogEntity> qw = new LambdaQueryWrapper<JobLogEntity>()
                .eq(JobLogEntity::getStatus, JobExecutionStatus.RUNNING.name())
                .orderByDesc(JobLogEntity::getStartTime);
        List<JobLogEntity> list = mapper.selectList(qw);
        return list.stream().map(converter::toListVO).toList();
    }

    public JobLogDetailVO detail(Long id, LocalDateTime startTime) {
        if (id == null || startTime == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "执行实例 ID 和开始时间不能为空");
        }
        // 接口精确到秒，按半开区间匹配数据库保留的微秒时间并裁剪分区。
        LocalDateTime second = startTime.withNano(0);
        JobLogEntity entity = mapper.selectOne(new LambdaQueryWrapper<JobLogEntity>()
                .eq(JobLogEntity::getId, id)
                .ge(JobLogEntity::getStartTime, second)
                .lt(JobLogEntity::getStartTime, second.plusSeconds(1)));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "执行实例不存在");
        }
        return converter.toDetailVO(entity);
    }
}
