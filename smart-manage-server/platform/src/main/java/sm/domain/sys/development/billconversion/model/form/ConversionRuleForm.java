package sm.domain.sys.development.billconversion.model.form;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.development.formula.contract.FormulaDefinition;

@Schema(description = "单据转换规则定义。单头作用域为 head，分录和字段按稳定标识绑定")
public record ConversionRuleForm(
        @Schema(description = "规则格式版本") int schemaVersion,
        @Schema(description = "源对象") Endpoint source,
        @Schema(description = "目标定义或字段") Endpoint target,
        @Schema(description = "目标业务日期表达式") Value bizDate,
        @Schema(description = "适用条件") Filter condition,
        @Schema(description = "各分录生成方式") List<Entry> entries,
        @Schema(description = "字段映射") List<Mapping> mappings,
        @Schema(description = "按执行顺序绑定的插件") List<Plugin> plugins,
        @Schema(description = "允许同一张源单通过本规则多次主动下推") @JsonSetter(nulls = Nulls.AS_EMPTY) boolean allowRepeat,
        @Schema(description = "目标保存时的累计反写") List<Writeback> writebacks,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "按目标字段分单与合行") Grouping grouping) {
    public ConversionRuleForm(int schemaVersion, Endpoint source, Endpoint target, Value bizDate, Filter condition, List<Entry> entries,
            List<Mapping> mappings, List<Plugin> plugins, boolean allowRepeat, List<Writeback> writebacks) {
        this(schemaVersion, source, target, bizDate, condition, entries, mappings, plugins, allowRepeat, writebacks, null);
    }

    @Schema(description = "按稳定字段标识执行的分组配置")
    public record Grouping(@Schema(description = "单头分组依据，空集合合为一单") List<String> headFields,
            @Schema(description = "合行依据，空集合保留源行") List<String> lineFields,
            @Schema(description = "分配时由用户补充的目标字段") List<String> parameters,
            @Schema(description = "非分组字段归并算法，默认要求一致") Map<String, String> reductions,
            @Schema(description = "是否允许追加到兼容草稿") boolean append) {
    }

    public ConversionRuleForm {
        writebacks = writebacks == null ? List.of() : writebacks;
    }

    @Schema(description = "保存时按目标单头数值的变化量反写源单头累计字段")
    public record Writeback(
            @Schema(description = "源单累计字段标识") String sourceFieldId,
            @Schema(description = "目标单贡献字段标识") String targetFieldId) {
    }

    @Schema(description = "版本化的对象引用")
    public record Endpoint(
            @Schema(description = "对象业务键") String objectKey,
            @Schema(description = "对象定义版本") int version) {
    }

    @Schema(description = "目标字段定位")
    public record Target(
            @Schema(description = "单头或分录作用域") String scope,
            @Schema(description = "字段稳定标识") String fieldId) {
    }

    @Schema(description = "目标明细生成策略")
    public record Entry(
            @Schema(description = "目标分录标识") String targetEntryId,
            @Schema(description = "处理方式") String mode,
            @Schema(description = "源分录标识") String sourceEntryId,
            @Schema(description = "源行筛选条件") Filter filter,
            @Schema(description = "逐行分次下推的源数量字段稳定标识") @JsonInclude(JsonInclude.Include.NON_NULL) String sourceQuantityFieldId,
            @Schema(description = "接收本次数量的目标分录字段稳定标识") @JsonInclude(JsonInclude.Include.NON_NULL) String targetQuantityFieldId) {
        public Entry(String targetEntryId, String mode, String sourceEntryId, Filter filter) {
            this(targetEntryId, mode, sourceEntryId, filter, null, null);
        }

        public boolean hasQuantityBinding() {
            return sourceQuantityFieldId != null || targetQuantityFieldId != null;
        }
    }

    @Schema(description = "单个可写目标的取值配置")
    public record Mapping(
            @Schema(description = "目标定义或字段") Target target,
            @Schema(description = "取值内容") Value value,
            @Schema(description = "空值处理方式") String onNull,
            @Schema(description = "聚合设置") Aggregate aggregate) {
    }

    @Schema(description = "明细聚合范围及算法")
    public record Aggregate(
            @Schema(description = "源分录标识") String sourceEntryId,
            @Schema(description = "处理方式") String mode,
            @Schema(description = "源行筛选条件") Filter filter,
            @Schema(description = "合计时是否跳过空值") boolean skipNull) {
    }

    @Schema(description = "同一作用域的条件组")
    public record Filter(
            @Schema(description = "全部或任一条件成立") String logic,
            @Schema(description = "筛选条件集合") List<Condition> conditions) {
    }

    @Schema(description = "单项条件")
    public record Condition(
            @Schema(description = "左侧取值表达式") Value left,
            @Schema(description = "比较运算符") String operator,
            @Schema(description = "比较值") Object right) {
    }

    /** 固定值按上下文确定类型。函数只接收基本取值，分支不允许嵌套条件。 */
    @Schema(description = "按类型区分的取值表达式")
    public record Value(
            @Schema(description = "取值方式") String kind,
            @Schema(description = "系统字段或已登记的版本键") String key,
            @Schema(description = "单头或分录作用域") String scope,
            @Schema(description = "字段稳定标识") String fieldId,
            @Schema(description = "引用属性标识") String propertyId,
            @Schema(description = "固定值") Object literal,
            @Schema(description = "有序的函数入参") List<Value> arguments,
            @Schema(description = "按优先级排列的条件分支") List<Branch> branches,
            @Schema(description = "未命中时的取值") Value otherwise,
            @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "在线函数随规则冻结的公式及依赖") FormulaDefinition formula) {
        public Value(String kind, String key, String scope, String fieldId, String propertyId, Object literal, List<Value> arguments, List<Branch> branches, Value otherwise) {
            this(kind, key, scope, fieldId, propertyId, literal, arguments, branches, otherwise, null);
        }
    }

    @Schema(description = "按顺序匹配的条件分支")
    public record Branch(
            @Schema(description = "适用条件") Filter condition,
            @Schema(description = "取值内容") Value value) {
    }

    @Schema(description = "转换插件绑定")
    public record Plugin(
            @Schema(description = "系统字段或已登记的版本键") String key,
            @Schema(description = "启用标志") boolean enabled,
            @Schema(description = "参数名与字段标识绑定") Map<String, String> bindings) {
    }

    /** 临时试算项单独传入，禁止进入发布定义。 */
    @Schema(description = "临时试算项")
    public record Probe(
            @Schema(description = "试算项名称") String name,
            @Schema(description = "期望的数据类型") String type,
            @Schema(description = "取值内容") Value value) {
    }
}
