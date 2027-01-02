package sm.domain.sys.development.appsolution.model.form;

import java.util.List;
import java.util.Map;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

/** 计划只接收资源身份和用户选择。定义、权限和版本依据均从本地读取。 */
@Schema(description = "保存应用复制或协同发布计划")
public record ApplicationReleaseForm(
        @Schema(description = "ID") Long id,
        @Schema(description = "计划并发版本") Integer version,
        @Schema(description = "来源领域与应用编码，以点分隔") @NotBlank @Size(max = 81) String application,
        @Schema(description = "复制应用或协同发布") @NotNull Mode mode,
        @Schema(description = "目标领域与应用编码，以点分隔") @NotBlank @Size(max = 81) String target,
        @Schema(description = "应用名称") @NotBlank @Size(max = 255) String name,
        @Schema(description = "选中的成员及其映射") @NotEmpty @Size(max = 100) List<@NotNull @Valid Choice> items) {
    @Schema(description = "复制应用或协同发布")
    public enum Mode {
        COPY, PUBLISH
    }

    @Schema(description = "资源类型")
    public enum Kind {
        BILL, RULE, REPORT, HOME, FLOW, PRINT
    }

    @Schema(description = "资源处理方式")
    public enum Action {
        COPY, SHARE, REPLACE, PUBLISH, REBIND
    }

    @Schema(description = "资源的来源及目标映射")
    public record Choice(
            @Schema(description = "资源类型") @NotNull Kind kind,
            @Schema(description = "资源键或编码") @NotBlank @Size(max = 150) String key,
            @Schema(description = "成员处理方式") @NotNull Action action,
            @Schema(description = "目标资源键或编码") @NotBlank @Size(max = 150) String targetKey,
            @Schema(description = "实体标识到物理表名的映射") @NotNull @Size(max = 100) Map<@NotBlank @Size(max = 128) String, @NotBlank @Size(max = 50) String> tables) {
        public boolean shared() {
            return action == Action.SHARE || action == Action.REPLACE;
        }

        public String identity() {
            return kind + "/" + key;
        }
    }

    @Schema(description = "查询指定应用的可选发布资源")
    public record Catalog(
            @Schema(description = "来源领域与应用编码，以点分隔") @NotBlank @Size(max = 81) String application,
            @Schema(description = "复制应用或协同发布") @NotNull Mode mode) {
    }

    @Schema(description = "查询本人在指定应用的发布计划")
    public record ListPlans(
            @Schema(description = "来源领域与应用编码，以点分隔") @NotBlank @Size(max = 81) String application) {
    }

    @Schema(description = "读取本人的发布计划")
    public record Open(
            @Schema(description = "ID") @NotNull Long id) {
    }

    @Schema(description = "预检已保存的计划版本")
    public record Check(
            @Schema(description = "ID") @NotNull Long id,
            @Schema(description = "计划并发版本") @NotNull Integer version) {
    }

    @Schema(description = "执行已预检的计划版本")
    public record Execute(
            @Schema(description = "ID") @NotNull Long id,
            @Schema(description = "计划并发版本") @NotNull Integer version,
            @Schema(description = "幂等请求号，原请求重试时保持一致") @NotBlank String requestId) {
    }
}
