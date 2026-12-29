package sm.domain.sys.development.billdesign.model.vo;

import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "引用提供方公开的候选投影")
public record BillReferenceVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "编码") String number,
        @Schema(description = "名称") String name,
        @Schema(description = "已选择的引用属性，以稳定属性标识取值") Map<String, String> properties) {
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
