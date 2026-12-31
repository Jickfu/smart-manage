package sm.domain.sys.development.billdesign.model.vo;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "引用提供方公开的候选投影")
public record BillReferenceVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "编码") String number,
        @Schema(description = "名称") String name,
        @Schema(description = "已选择的引用属性，以稳定属性标识取值") Map<String, String> properties,
        @Schema(description = "历史引用是否已停用，仅用于回显") @JsonInclude(JsonInclude.Include.NON_DEFAULT) boolean disabled) {
    public BillReferenceVO(Long id, String number, String name, Map<String, String> properties) {
        this(id, number, name, properties, false);
    }

    public BillReferenceVO(Long id, String number, String name) {
        this(id, number, name, Map.of());
    }

    public String value(String property) {
        return switch (property) {
            case "id" -> id.toString();
            case "number" -> number;
            case "name" -> name;
            default -> properties.get(property);
        };
    }
}
