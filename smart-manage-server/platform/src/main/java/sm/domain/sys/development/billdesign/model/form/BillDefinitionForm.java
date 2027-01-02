package sm.domain.sys.development.billdesign.model.form;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.billdesign.contract.BillAttachmentSpec;
import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillNumbering;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;

@Schema(description = "单据对象设计定义")
public record BillDefinitionForm(
        @Schema(description = "领域、应用与对象的稳定业务键") String objectKey,
        @Schema(description = "单据名称") String name,
        @Schema(description = "单头和明细实体") List<Section> entities,
        @Schema(description = "编辑页布局根节点") Control layout,
        @Schema(description = "列表展示的单头字段标识") List<String> listFields,
        @Schema(description = "允许的操作") List<String> operations,
        @Schema(description = "按顺序配置的插件绑定") List<Binding> plugins,
        @Schema(description = "列表布局与查询方案") BillListView listView,
        @Schema(description = "提交时是否必须发起审批") @JsonSetter(nulls = Nulls.AS_EMPTY) boolean workflowEnabled,
        @Schema(description = "业务基础资料配置，单据不设置") @JsonInclude(JsonInclude.Include.NON_NULL) MasterDataSpec masterData,
        @Schema(description = "自动编号设置，空时保持原有编号方式") @JsonInclude(JsonInclude.Include.NON_NULL) BillNumbering numbering,
        @Schema(description = "整单附件策略") @JsonInclude(JsonInclude.Include.NON_NULL) BillAttachmentSpec attachments,
        @Schema(description = "单据按角色控制的数据范围") @JsonInclude(JsonInclude.Include.NON_NULL) BillDataPolicy dataPolicy,
        @Schema(description = "下推后禁止补录的单头字段标识") @JsonInclude(JsonInclude.Include.NON_NULL) List<String> sourceLockedFields,
        @Schema(description = "按实体绑定的业务规则") @JsonInclude(JsonInclude.Include.NON_NULL) List<BillRuleForm> rules,
        @Schema(description = "可配置的业务操作") @JsonInclude(JsonInclude.Include.NON_NULL) List<BillActionForm> commands) {
    public BillDefinitionForm(String objectKey, String name, List<Section> entities, Control layout, List<String> listFields, List<String> operations, List<Binding> plugins, BillListView listView, boolean workflowEnabled, MasterDataSpec masterData, BillNumbering numbering, BillAttachmentSpec attachments, BillDataPolicy dataPolicy, List<String> sourceLockedFields) {
        this(objectKey, name, entities, layout, listFields, operations, plugins, listView, workflowEnabled, masterData, numbering, attachments, dataPolicy, sourceLockedFields, null, null);
    }

    public BillDefinitionForm(String objectKey, String name, List<Section> entities, Control layout, List<String> listFields, List<String> operations, List<Binding> plugins, BillListView listView, boolean workflowEnabled, MasterDataSpec masterData) {
        this(objectKey, name, entities, layout, listFields, operations, plugins, listView, workflowEnabled, masterData, null, null, null, null);
    }

    public BillDefinitionForm(String objectKey, String name, List<Section> entities, Control layout, List<String> listFields, List<String> operations, List<Binding> plugins, BillListView listView, boolean workflowEnabled) {
        this(objectKey, name, entities, layout, listFields, operations, plugins, listView, workflowEnabled, null);
    }

    public boolean hasMasterData() {
        return masterData != null;
    }

    public String objectKind() {
        return hasMasterData() ? "MASTER_DATA" : "BILL";
    }

    public BillDefinitionForm(String objectKey, String name, List<Section> entities, Control layout, List<String> listFields, List<String> operations, List<Binding> plugins, BillListView listView) {
        this(objectKey, name, entities, layout, listFields, operations, plugins, listView, false);
    }
    @Schema(description = "单据主实体或明细定义")
    public record Section(
            @Schema(description = "实体稳定标识") String id,
            @Schema(description = "实体业务键，首项为head") String key,
            @Schema(description = "实体名称") String name,
            @Schema(description = "物理表名，仅设计端可见") String tableName,
            @Schema(description = "当前实体字段列表") List<Field> fields,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "所属父分录稳定标识") String parentEntryId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "按父行核对数量的父字段标识") String parentQuantityFieldId,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "提交时按所属父行求和的子字段标识") String quantityFieldId) {
        public Section(String id, String key, String name, String tableName, List<Field> fields) {
            this(id, key, name, tableName, fields, null, null, null);
        }

    }

    @Schema(description = "单据字段定义")
    public record Field(
            @Schema(description = "字段稳定标识") String id,
            @Schema(description = "字段业务键") String key,
            @Schema(description = "字段名称") String name,
            @Schema(description = "字段类型，文本、整数、金额、布尔、日期或引用") String type,
            @Schema(description = "物理列名，仅设计端可见") String column,
            @Schema(description = "保存时是否必填") Boolean required,
            @Schema(description = "文本字符上限，默认255") Integer maxLength,
            @Schema(description = "金额总精度，默认16") Integer precision,
            @Schema(description = "金额小数位，默认2") Integer scale,
            @Schema(description = "基础资料分类编码") String category,
            @Schema(description = "枚举项，值为稳定编码") List<Choice> options,
            @Schema(description = "引用的资料对象") String target,
            @Schema(description = "初始化、输入限制及联动规则") BillFieldRules rules,
            @Schema(description = "业务单据引用的目标和允许读取的属性") BillObjectRef objectRef) {

    }

    @Schema(description = "单据枚举项")
    public record Choice(
            @Schema(description = "存储值") String value,
            @Schema(description = "显示名") String label,
            @Schema(description = "停用后不可新增选择") Boolean disabled) {

    }

    @Schema(description = "布局节点")
    public record Control(
            @Schema(description = "控件稳定标识") String id,
            @Schema(description = "伸缩容器、字段面板、明细表格或字段") String type,
            @Schema(description = "控件标题") String title,
            @Schema(description = "绑定的字段标识") String fieldId,
            @Schema(description = "绑定的分录标识") String entityId,
            @Schema(description = "有序子节点") List<Control> children,
            @Schema(description = "行或列方向") String direction,
            @Schema(description = "是否允许换行") Boolean wrap,
            @Schema(description = "间距像素数") Integer gap,
            @Schema(description = "剩余空间占比权重") Integer grow,
            @Schema(description = "主轴排列") String justify,
            @Schema(description = "交叉轴对齐") String align,
            @Schema(description = "字段布局面板最大列数，1 至 4，默认 4") Integer maxColumns,
            @Schema(description = "跨列数") Integer columnSpan,
            @Schema(description = "是否占整行") Boolean fullWidth,
            @Schema(description = "是否多行文本") Boolean multiline,
            @Schema(description = "输入提示") String placeholder,
            @Schema(description = "宽度像素数") Integer width,
            @Schema(description = "字号像素数") Integer fontSize,
            @Schema(description = "是否加粗") Boolean bold,
            @Schema(description = "文本颜色") String color,
            @Schema(description = "卡片允许折叠") Boolean collapsible,
            @Schema(description = "卡片默认收起") Boolean defaultCollapsed,
            @Schema(description = "值文字颜色") String valueColor,
            @Schema(description = "值背景颜色") String valueBackground,
            @Schema(description = "值对齐方式") String valueAlign,
            @Schema(description = "值字号") Integer valueFontSize,
            @Schema(description = "字段编辑样式与提示") InputOptions input) {
    }

    @Schema(description = "字段输入控件设置，不改变字段存储和校验规则")
    public record InputOptions(
            @Schema(description = "帮助信息") String help,
            @Schema(description = "显示前缀") String prefix,
            @Schema(description = "显示后缀") String suffix,
            @Schema(description = "多行文本行数") Integer rows,
            @Schema(description = "自动调整高度") Boolean autoSize,
            @Schema(description = "显示字符计数") Boolean showCount,
            @Schema(description = "使用千分位") Boolean groupDigits,
            @Schema(description = "增减步长") String step,
            @Schema(description = "枚举或布尔控件的展示方式") String presentation) {

    }

    @Schema(description = "插件绑定条目")
    public record Binding(
            @Schema(description = "绑定稳定标识") String id,
            @Schema(description = "插件注册键") String key,
            @Schema(description = "事件名称") String event,
            @Schema(description = "是否启用") Boolean enabled,
            @Schema(description = "参数键与实体字段标识的映射") Map<String, String> bindings,
            @Schema(description = "触发值改变事件的字段标识") String triggerId,
            @Schema(description = "分录服务插件逐行绑定的实体标识") @JsonInclude(JsonInclude.Include.NON_NULL) String entityId) {
        public Binding(String id, String key, String event, Boolean enabled, Map<String, String> bindings, String triggerId) {
            this(id, key, event, enabled, bindings, triggerId, null);
        }

    }
}
