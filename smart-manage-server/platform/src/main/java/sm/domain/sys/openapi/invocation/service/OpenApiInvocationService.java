package sm.domain.sys.openapi.invocation.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.openapi.common.model.form.OpenApiListForm;
import sm.domain.sys.openapi.invocation.mapper.OpenApiInvocationLogMapper;
import sm.domain.sys.openapi.invocation.model.entity.OpenApiInvocationLogEntity;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.time.BusinessTime;

/** 调用监控查询，只有按分区定位的单条详情读取脱敏正文。 */
@Service
@RequiredArgsConstructor
public class OpenApiInvocationService {
    private static final Map<String, ListQueryUtil.Field<OpenApiInvocationLogEntity>> INVOCATION_LIST_FIELDS = Map.ofEntries(
            Map.entry("requestTime", ListQueryUtil.dateTime(OpenApiInvocationLogEntity::getRequestTime, true)),
            Map.entry("applicationNumber", ListQueryUtil.string(OpenApiInvocationLogEntity::getApplicationNumber, true)),
            Map.entry("operationKey", ListQueryUtil.string(OpenApiInvocationLogEntity::getOperationKey, true)),
            Map.entry("requestId", ListQueryUtil.string(OpenApiInvocationLogEntity::getRequestId, false)),
            Map.entry("traceId", ListQueryUtil.string(OpenApiInvocationLogEntity::getTraceId, false)),
            Map.entry("clientIp", ListQueryUtil.string(OpenApiInvocationLogEntity::getClientIp, false)),
            Map.entry("credentialKeyId", ListQueryUtil.string(OpenApiInvocationLogEntity::getCredentialKeyId, false)),
            Map.entry("resultType", ListQueryUtil.enumeration(OpenApiInvocationLogEntity::getResultType, false)),
            Map.entry("resultCode", ListQueryUtil.number(OpenApiInvocationLogEntity::getResultCode, true)),
            Map.entry("durationMs", ListQueryUtil.number(OpenApiInvocationLogEntity::getDurationMs, true)));

    private final OpenApiInvocationLogMapper invocationLogMapper;

    public PageData<Map<String, Object>> invocationList(OpenApiListForm form) {
        LambdaQueryWrapper<OpenApiInvocationLogEntity> wrapper = new LambdaQueryWrapper<>();
        // 正文仅由详情读取，分页查询保持轻量，避免携带全部报文。
        wrapper.select(OpenApiInvocationLogEntity::getId, OpenApiInvocationLogEntity::getRequestTime,
                OpenApiInvocationLogEntity::getApplicationId, OpenApiInvocationLogEntity::getApplicationNumber,
                OpenApiInvocationLogEntity::getCredentialKeyId, OpenApiInvocationLogEntity::getOperationKey,
                OpenApiInvocationLogEntity::getRequestId, OpenApiInvocationLogEntity::getTraceId,
                OpenApiInvocationLogEntity::getClientIp, OpenApiInvocationLogEntity::getResultType,
                OpenApiInvocationLogEntity::getResultCode, OpenApiInvocationLogEntity::getDurationMs,
                OpenApiInvocationLogEntity::getRequestBytes, OpenApiInvocationLogEntity::getResponseBytes,
                OpenApiInvocationLogEntity::getErrorMessage);
        if (form.getKeyword() != null && !form.getKeyword().isBlank()) {
            // 快速定位完整请求或链路标识，分组后仍须同时满足列表的其他筛选条件。
            String keyword = form.getKeyword().trim();
            wrapper.and(query -> query.eq(OpenApiInvocationLogEntity::getRequestId, keyword)
                    .or().eq(OpenApiInvocationLogEntity::getTraceId, keyword));
        }
        wrapper.eq(form.getApplicationId() != null, OpenApiInvocationLogEntity::getApplicationId,
                form.getApplicationId())
                .eq(form.getOperationKey() != null && !form.getOperationKey().isBlank(),
                        OpenApiInvocationLogEntity::getOperationKey, form.getOperationKey())
                .eq(form.getResultType() != null && !form.getResultType().isBlank(),
                        OpenApiInvocationLogEntity::getResultType, form.getResultType());
        ListQueryUtil.apply(wrapper, form, INVOCATION_LIST_FIELDS);
        if (!ListQueryUtil.hasSort(form)) {
            wrapper.orderByDesc(OpenApiInvocationLogEntity::getRequestTime);
        }
        wrapper.orderByDesc(OpenApiInvocationLogEntity::getId);
        Page<OpenApiInvocationLogEntity> page = invocationLogMapper.selectPage(
                new Page<>(form.getPageNum(), form.getPageSize()), wrapper);
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(),
                page.getRecords().stream().map(this::invocationMap).toList());
    }

    public Map<String, Object> invocationStats(boolean includeOperations) {
        return invocationStats(includeOperations, Clock.systemUTC());
    }

    Map<String, Object> invocationStats(boolean includeOperations, Clock clock) {
        // 汇总和按接口统计共用与首页相同的左闭右开时间窗口。
        var end = LocalDateTime.now(clock.withZone(BusinessTime.ZONE)).truncatedTo(ChronoUnit.MICROS);
        var begin = end.minusHours(24);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", invocationLogMapper.selectLast24HoursSummary(begin, end));
        if (includeOperations) {
            result.put("operations", invocationLogMapper.selectLast24HoursByOperation(begin, end));
        }
        return result;
    }

    public Map<String, Object> invocationDetail(Long id, LocalDateTime requestTime) {
        if (id == null || requestTime == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "调用日志 ID 和请求时间不能为空");
        }
        // 公共 JSON 时间格式只传到秒，数据库保留微秒；秒区间同时保证详情可回查与分区裁剪。
        LocalDateTime requestSecond = requestTime.withNano(0);
        OpenApiInvocationLogEntity entity = invocationLogMapper.selectOne(
                new LambdaQueryWrapper<OpenApiInvocationLogEntity>()
                        .eq(OpenApiInvocationLogEntity::getId, id)
                        .ge(OpenApiInvocationLogEntity::getRequestTime, requestSecond)
                        .lt(OpenApiInvocationLogEntity::getRequestTime, requestSecond.plusSeconds(1)));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "调用日志不存在");
        }
        Map<String, Object> result = invocationMap(entity);
        result.put("requestBody", entity.getRequestBody());
        result.put("responseBody", entity.getResponseBody());
        result.put("requestBodyTruncated", Boolean.TRUE.equals(entity.getRequestBodyTruncated()));
        result.put("responseBodyTruncated", Boolean.TRUE.equals(entity.getResponseBodyTruncated()));
        return result;
    }

    private Map<String, Object> invocationMap(OpenApiInvocationLogEntity entity) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", entity.getId());
        result.put("requestTime", entity.getRequestTime());
        result.put("applicationId", entity.getApplicationId());
        result.put("applicationNumber", entity.getApplicationNumber());
        result.put("credentialKeyId", entity.getCredentialKeyId());
        result.put("operationKey", entity.getOperationKey());
        result.put("requestId", entity.getRequestId());
        result.put("traceId", entity.getTraceId());
        result.put("clientIp", entity.getClientIp());
        result.put("resultType", entity.getResultType());
        result.put("resultCode", entity.getResultCode());
        result.put("durationMs", entity.getDurationMs());
        result.put("requestBytes", entity.getRequestBytes());
        result.put("responseBytes", entity.getResponseBytes());
        result.put("errorMessage", entity.getErrorMessage());
        return result;
    }
}
