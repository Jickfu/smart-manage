package sm.domain.sys.openapi.management.model.form;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "开放接口目录导出输入表单")
public record OpenApiCatalogExportForm(
        @Schema(description = "ID 列表") @NotEmpty @Size(max = 100) List<Long> ids) {
}
