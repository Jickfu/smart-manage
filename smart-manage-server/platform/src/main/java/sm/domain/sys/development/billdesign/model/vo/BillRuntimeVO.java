package sm.domain.sys.development.billdesign.model.vo;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillAttachmentSpec;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Binding;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Choice;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Control;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.form.BillRuleForm;

@Schema(description = "已发布单据的页面描述")
public record BillRuntimeVO(
        @Schema(description = "发布版本") Integer publishedVersion,
        @Schema(description = "当前组织标识") Long orgId,
        @Schema(description = "不含物理映射及服务端插件的页面定义") Page definition,
        @Schema(description = "当前用户可执行的操作") List<String> permissions) {

    @Schema(description = "页面可用的业务结构")
    public record Page(
            @Schema(description = "单据键") String objectKey,
            @Schema(description = "名称") String name,
            @Schema(description = "单头和分录") List<Section> entities,
            @Schema(description = "编辑布局") Control layout,
            @Schema(description = "基础列表字段") List<String> listFields,
            @Schema(description = "配置的操作") List<String> operations,
            @Schema(description = "启用的客户端插件") List<Binding> plugins,
            @Schema(description = "列表布局") BillListView listView,
            @Schema(description = "提交时是否必须发起审批") boolean workflowEnabled,
            @Schema(description = "基础资料的结构与引用设置，单据为空") MasterDataSpec masterData,
            @Schema(description = "是否自动编号") Boolean automaticNumber,
            @Schema(description = "附件设置") BillAttachmentSpec attachments,
            @Schema(description = "本人字段与范围操作") BillDataPolicy dataPolicy,
            @Schema(description = "启用的业务规则") List<BillRuleForm> rules,
            @Schema(description = "已启用的按钮，不包含处理器和参数") List<Command> commands) {
    }

    @Schema(description = "可显示的操作入口")
    public record Command(
            @Schema(description = "操作编码") String id,
            @Schema(description = "按钮名称") String name,
            @Schema(description = "标准操作或 custom") String operation,
            @Schema(description = "显示位置") List<String> positions,
            @Schema(description = "图标键") String icon,
            @Schema(description = "操作可用条件") BillFieldRules.Condition enabledWhen,
            @Schema(description = "批量提交方式") String batchMode,
            @Schema(description = "执行前展示服务变更") Boolean preview) {

    }

    @Schema(description = "表单实体")
    public record Section(
            @Schema(description = "实体标识") String id,
            @Schema(description = "实体键") String key,
            @Schema(description = "实体名") String name,
            @Schema(description = "业务字段") List<Field> fields,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "所属父分录稳定标识") String parentEntryId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "按父行核对数量的父字段标识") String parentQuantityFieldId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "提交时按所属父行求和的子字段标识") String quantityFieldId) {
        public Section(String id, String key, String name, List<Field> fields) {
            this(id, key, name, fields, null, null, null);
        }
    }

    @Schema(description = "表单字段")
    public record Field(
            @Schema(description = "字段标识") String id,
            @Schema(description = "业务键") String key,
            @Schema(description = "名称") String name,
            @Schema(description = "类型") String type,
            @Schema(description = "保存时必填") Boolean required,
            @Schema(description = "文本长度上限") Integer maxLength,
            @Schema(description = "总精度") Integer precision,
            @Schema(description = "小数位") Integer scale,
            @Schema(description = "通用资料分类") String category,
            @Schema(description = "枚举值") List<Choice> options,
            @Schema(description = "引用对象") String target,
            @Schema(description = "字段规则") BillFieldRules rules,
            @Schema(description = "已发布的单据引用与选定属性") BillObjectRef objectRef,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "额外授权限制，HIDDEN 不可读、READ_ONLY 只读") String access) {
        public Field limit(String restriction) {
            boolean hidden = "HIDDEN".equals(restriction);
            return new Field(id, key, name, type, required, maxLength, precision, scale, category, options, target,
                    hidden ? null : rules, hidden ? null : objectRef, restriction);
        }
    }
}
