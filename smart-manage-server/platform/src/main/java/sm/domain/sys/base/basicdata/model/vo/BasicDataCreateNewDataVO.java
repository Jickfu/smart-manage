package sm.domain.sys.base.basicdata.model.vo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "新增资料固定的分类与编码方式")
public record BasicDataCreateNewDataVO(
        @Schema(description = "ID") Long id,
        @Schema(description = "分类编码") String number,
        @Schema(description = "分类名称") String name,
        @Schema(description = "节点编号模式，MANUAL 人工填写、AUTO_LOCKED 自动锁定、AUTO_DEFAULT 留空自动") String numberMode) {
}
