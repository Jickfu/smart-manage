package sm.domain.sys.development.billdesign.model.vo;

import java.time.LocalDateTime;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;

@Schema(description = "设计草稿与不可变发布历史")
public record BillHistoryVO(
        @Schema(description = "草稿修订号") int version,
        @Schema(description = "当前生效发布版本，未发布为零") int publishedVersion,
        @Schema(description = "本轮草稿曾合入的历史版本") List<Integer> restoredFrom,
        @Schema(description = "按发布版本倒序排列的历史") List<Entry> releases) {
    @Schema(description = "一条不可变发布记录的来源")
    public record Entry(
            @Schema(description = "发布版本号") int publishedVersion,
            @Schema(description = "发布时的名称") String name,
            @Schema(description = "发布人，账号已删除时为空") String publisher,
            @Schema(description = "发布时间") LocalDateTime publishedAt,
            @Schema(description = "发布来源说明") String source,
            @Schema(description = "发布前曾合入的历史版本，后续编辑仍可调整个别属性") List<Integer> restoredFrom) {
    }

    @Schema(description = "历史设计与可选择的显示变化")
    public record Preview(
            @Schema(description = "草稿修订号") int version,
            @Schema(description = "当前生效发布版本") int publishedVersion,
            @Schema(description = "所选版本的不可变定义") BillDefinitionForm definition,
            @Schema(description = "相对当前正式版本、可合入当前草稿的变更") List<Change> changes,
            @Schema(description = "所选版本与当前发布结构、现场结构的对照") List<Physical> physical) {
    }

    @Schema(description = "三方核对的单项显示属性")
    public record Change(
            @Schema(description = "按稳定标识生成的属性路径") String path,
            @Schema(description = "显示项名称") String label,
            @Schema(description = "当前正式值") String base,
            @Schema(description = "当前草稿值") String local,
            @Schema(description = "历史值") String incoming,
            @Schema(description = "HISTORY 可采用历史，CONFLICT 与本地修改冲突") String action) {
    }

    @Schema(description = "物理表、列、约束与索引的只读对照")
    public record Physical(
            @Schema(description = "对象种类 TABLE、COLUMN、CONSTRAINT 或 INDEX") String kind,
            @Schema(description = "名称") String name,
            @Schema(description = "业务编码，系统列或无对应字段时为空") String key,
            @Schema(description = "物理表名，含模式") String tableName,
            @Schema(description = "列名或索引名") String column,
            @Schema(description = "生效版本的预期结构") String published,
            @Schema(description = "数据库现场结构，未安装时为空") String actual,
            @Schema(description = "对照目标的结构") String candidate,
            @Schema(description = "现场结构与生效版本不一致或目标名称已被占用") boolean drift) {
    }
}
