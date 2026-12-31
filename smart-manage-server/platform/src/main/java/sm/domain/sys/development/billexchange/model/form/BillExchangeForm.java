package sm.domain.sys.development.billexchange.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.system.excel.DataExportLayout;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "以发布版本、组织和列表条件限定单据或资料交换范围")
public class BillExchangeForm extends BillListForm {
    @Schema(description = "打开交换窗口时的组织ID")
    private Long expectedOrgId;
    @Schema(description = "导入模板 IMPORT_TEMPLATE 或导出模板 EXPORT_TEMPLATE")
    private DataExportLayout layout;
    @Schema(description = "依次选择的字段键和表头，省略采用全部适用列")
    private List<Column> columns;
    @Schema(description = "已勾选的单据或资料ID，不传时按查询范围导出")
    private List<Long> ids;

    @Schema(description = "本次交换的列映射")
    public record Column(
            @Schema(description = "系统列键或实体业务键与字段业务键组成的路径") String key,
            @Schema(description = "工作表中的唯一列标题") String title) {
    }
}
