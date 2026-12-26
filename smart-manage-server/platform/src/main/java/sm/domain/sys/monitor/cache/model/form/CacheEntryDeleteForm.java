package sm.domain.sys.monitor.cache.model.form;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 缓存条目批量删除命令。
 */
@Schema(description = "缓存条目删除输入表单")
@Data
public class CacheEntryDeleteForm {
    @Schema(description = "待删除的受控缓存条目键列表")
    @Valid
    @NotEmpty
    @Size(max = 100)
    private List<@NotNull CacheEntryKeyForm> entries;
}
