package sm.domain.sys.openapi.management.model.form;

import java.nio.charset.StandardCharsets;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放接口目录测试输入表单")
public record OpenApiCatalogTestForm(
        @Schema(description = "待试调的 API 版本ID") @NotNull Long releaseId,
        @Schema(description = "接入应用 ID") @NotNull Long applicationId,
        @Schema(description = "选择试调身份时的应用版本") @NotNull Integer applicationVersion,
        @Schema(description = "试调请求 JSON 正文，UTF-8 编码不超过 64 KiB") @NotBlank String requestJson) {

    // 校验的是解开管理端表单后的 JSON 字节数，不能用 Java 字符串长度代替。
    @JsonIgnore
    @AssertTrue(message = "试调请求 JSON 不能超过 64 KiB")
    public boolean isRequestJsonSizeValid() {
        return requestJson == null || requestJson.getBytes(StandardCharsets.UTF_8).length <= 64 * 1024;
    }
}
