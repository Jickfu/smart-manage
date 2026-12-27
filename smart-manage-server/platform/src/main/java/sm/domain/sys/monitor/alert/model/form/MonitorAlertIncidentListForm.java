package sm.domain.sys.monitor.alert.model.form;

import java.time.LocalDate;

import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import sm.system.form.PageForm;

@Schema(description = "监控告警事件列表输入表单")
@Data
@EqualsAndHashCode(callSuper = true)
public class MonitorAlertIncidentListForm extends PageForm {
    @Schema(description = "精确定位事件的标识")
    private Long incidentId;
    @Size(max = 80)
    @Schema(description = "精确匹配规则编码")
    private String ruleCode;
    @Size(max = 100)
    @Schema(description = "精确匹配对象标识")
    private String scopeId;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @Schema(description = "事件开始日期下界，含当天")
    private LocalDate startDate;
    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
    @Schema(description = "事件开始日期上界，含当天")
    private LocalDate endDate;
    @Schema(description = "告警状态：ACTIVE 表示全部活动事件，或 PENDING、FIRING、RECOVERED、CLOSED")
    private String status;
    @Schema(description = "告警严重程度：INFO 提示、WARNING 警告、CRITICAL 严重")
    private String severity;
    @Schema(description = "监控作用对象类型：HOST 主机、INSTANCE 应用实例、DATABASE 数据库")
    private String scopeType;
    @Schema(description = "查询关键字")
    private String keyword;
}
