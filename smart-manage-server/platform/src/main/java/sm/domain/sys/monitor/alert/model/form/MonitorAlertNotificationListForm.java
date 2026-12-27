package sm.domain.sys.monitor.alert.model.form;

import jakarta.validation.constraints.NotNull;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "指定事件的邮件通知查询")
public class MonitorAlertNotificationListForm extends PageForm {
    @NotNull
    @Schema(description = "告警事件标识")
    private Long incidentId;
}
