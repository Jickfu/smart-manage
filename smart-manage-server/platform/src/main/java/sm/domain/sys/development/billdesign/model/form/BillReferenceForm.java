package sm.domain.sys.development.billdesign.model.form;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "已发布单据的引用候选查询")
public class BillReferenceForm extends BillListForm {
    @Schema(description = "引用字段标识")
    private String fieldId;
    @Schema(description = "查询场景，LIST 仅查询可见列表里已经引用的记录，默认使用编辑范围")
    private String scope;
    @Schema(description = "联动过滤所需的同行业务字段值")
    private Object filterValue;
    @Schema(description = "限定回显的有效候选标识，最多100项")
    private List<Long> ids;
}
