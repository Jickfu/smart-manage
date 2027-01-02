package sm.domain.sys.development.billprint.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billprint.contract.PrintTemplate;
import sm.domain.sys.development.report.model.form.ReportForms;

@Schema(description = "打印模板、版式与输出命令")
public final class PrintForms {
    private PrintForms() {
    }

    @Schema(description = "按应用列出打印模板")
    public record Application(@Schema(description = "应用编码") String application,
            @Schema(description = "比较或备份指定模板时传入完整编码") String key) {
        public Application(String application) {
            this(application, null);
        }
    }

    @Schema(description = "保存或预览版式")
    public record Draft(@Schema(description = "当前并发版本，新建为零") int version, @Schema(description = "版式") PrintTemplate definition,
            @Schema(description = "载入正式版后单独保存时核对的本地发布版本") Integer restoreVersion) {
        public Draft(int version, PrintTemplate definition) {
            this(version, definition, null);
        }
    }

    @Schema(description = "发布模板草稿")
    public record Publish(@Schema(description = "完整模板编码") String key, @Schema(description = "当前并发版本") int version) {
    }

    @Schema(description = "按来源列出可用的模板")
    public record Source(@Schema(description = "来源业务键") String key, @Schema(description = "来源版本") int version,
            @Schema(description = "单据或报表") String purpose) {
    }

    @Schema(description = "按已发布版本输出，业务值由服务端读取")
    public record Output(@Schema(description = "模板键，导出时为空") String template,
            @Schema(description = "模板发布版本") int version,
            @Schema(description = "已保存单据ID") List<Long> ids,
            @Schema(description = "报表版本及查询条件") ReportForms.Output report,
            @Schema(description = "输出格式，PDF 或 XLSX") String format) {
    }
}
