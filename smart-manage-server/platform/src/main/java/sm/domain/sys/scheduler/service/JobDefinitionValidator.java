package sm.domain.sys.scheduler.service;

import java.text.ParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

import lombok.RequiredArgsConstructor;
import org.quartz.CronExpression;
import org.quartz.Job;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.scheduler.contract.SchedulerJobDefinition;
import sm.domain.sys.scheduler.model.form.JobSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/**
 * 任务定义边界校验器。
 * 仅允许调度 Spring 容器中显式注册的 Job，禁止通过类名加载任意代码。
 */
@Component
@RequiredArgsConstructor
class JobDefinitionValidator {

    private final ApplicationContext applicationContext;
    private final JsonMapper jsonMapper;
    private final AppReferenceService appReferenceService;

    public void validate(JobSaveForm form) {
        validate(form.getCronExpression(), form.getJobClassName().trim(), form.getJobData());
    }

    void validate(String cronExpression, String jobClassName, String jobData) {
        requireFutureTrigger(cronExpression, new Date());
        resolveJobClass(jobClassName);
        parseJobData(jobData);
    }

    static CronExpression requireFutureTrigger(String cronExpression, Date startTime) {
        try {
            CronExpression expression = new CronExpression(cronExpression.trim());
            expression.setTimeZone(TimeZone.getTimeZone(BusinessTime.ZONE));
            if (expression.getNextValidTimeAfter(startTime) == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "Cron 表达式没有未来的触发时间，请修改任务定义");
            }
            return expression;
        } catch (ParseException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "Cron 表达式不合法");
        }
    }

    public Class<? extends Job> resolveJobClass(String className) {
        return jobClasses().stream()
                .filter(jobClass -> jobClass.getName().equals(className))
                .findFirst()
                .orElseThrow(() -> new BizException(ResultEnum.CONFIG_ERROR, "任务类未在系统中注册: " + className));
    }

    public List<Map<String, String>> availableJobClasses() {
        List<Class<? extends Job>> classes = jobClasses().stream()
                .sorted(Comparator.comparing(Class::getName))
                .toList();
        Set<String> appNumbers = new HashSet<>();
        for (Class<? extends Job> jobClass : classes) {
            SchedulerJobDefinition definition = jobClass.getAnnotation(SchedulerJobDefinition.class);
            if (definition != null && !definition.appNumber().isBlank()) {
                appNumbers.add(definition.appNumber());
            }
        }
        Map<String, AppEntity> apps = new HashMap<>();
        for (AppEntity app : appReferenceService.findByNumbers(appNumbers)) {
            apps.put(app.getNumber(), app);
        }
        List<Map<String, String>> result = new ArrayList<>();
        for (Class<? extends Job> jobClass : classes) {
            Map<String, String> item = new LinkedHashMap<>();
            SchedulerJobDefinition definition = jobClass.getAnnotation(SchedulerJobDefinition.class);
            item.put("className", jobClass.getName());
            item.put("simpleName", jobClass.getSimpleName());
            item.put("description", definition == null ? "" : definition.description());
            item.put("parameterTemplate", definition == null ? "{}" : definition.parameterTemplate());
            if (definition != null && !definition.appNumber().isBlank()) {
                AppEntity app = apps.get(definition.appNumber());
                if (app == null) {
                    throw new BizException(ResultEnum.CONFIG_ERROR, "任务默认所属应用不存在：" + definition.appNumber());
                }
                item.put("appId", app.getId().toString());
                item.put("appNumber", app.getNumber());
                item.put("appName", app.getName());
            }
            result.add(item);
        }
        return result;
    }

    public Map<String, Object> parseJobData(String jobDataJson) {
        if (jobDataJson == null || jobDataJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parameters = jsonMapper.readValue(jobDataJson, new TypeReference<>() {
            });
            if (parameters == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "任务参数必须是合法的 JSON 对象");
            }
            return parameters;
        } catch (JacksonException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "任务参数必须是合法的 JSON 对象");
        }
    }

    private List<Class<? extends Job>> jobClasses() {
        return applicationContext.getBeansOfType(Job.class).values().stream()
                .map(AopUtils::getTargetClass)
                .filter(Job.class::isAssignableFrom)
                .filter(jobClass -> jobClass != ManagedJobDispatcher.class)
                .<Class<? extends Job>>map(JobDefinitionValidator::asJobClass)
                .distinct()
                .toList();
    }

    private static Class<? extends Job> asJobClass(Class<?> jobClass) {
        return jobClass.asSubclass(Job.class);
    }
}
