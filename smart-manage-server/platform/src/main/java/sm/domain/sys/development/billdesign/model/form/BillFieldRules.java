package sm.domain.sys.development.billdesign.model.form;

import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "字段默认值、约束和引用筛选规则")
public record BillFieldRules(
        @Schema(description = "文本最少字符数") Integer minLength,
        @Schema(description = "数值或日期下限，包含边界") String min,
        @Schema(description = "数值或日期上限，包含边界") String max,
        @Schema(description = "作为下限的同实体字段标识") String minFieldId,
        @Schema(description = "作为上限的同实体字段标识") String maxFieldId,
        @Schema(description = "新增行固定默认值，采用字段自身的业务值类型") Object defaultValue,
        @Schema(description = "默认值来源，固定值、当前人、当前组织、业务日期、同行字段或引用属性") String defaultSource,
        @Schema(description = "默认来源字段标识，引用允许从单头带入分录") String defaultFieldId,
        @Schema(description = "由服务端合计的同类型分录字段标识") String sumFieldId,
        @Schema(description = "始终只读") Boolean readOnly,
        @Schema(description = "始终隐藏") Boolean hidden,
        @Schema(description = "提交时必填") Boolean submitRequired,
        @Schema(description = "显示条件") Condition visibleWhen,
        @Schema(description = "必填条件") Condition requiredWhen,
        @Schema(description = "只读条件") Condition readOnlyWhen,
        @Schema(description = "多选最少项数") Integer minCount,
        @Schema(description = "多选最多项数") Integer maxCount,
        @Schema(description = "引用显示名称、编码或两者") String display,
        @Schema(description = "引用候选过滤条件") Filter filter,
        @Schema(description = "默认值来源为单选引用时，带入本字段的属性标识") String referenceProperty,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "分组引用条件和适用前提") ReferenceSelection selection,
        @JsonInclude(JsonInclude.Include.NON_NULL) @Schema(description = "仅向未填写的字段带入") Boolean onlyEmpty,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty(access = JsonProperty.Access.READ_ONLY) @Schema(description = "运行页过滤来源，值为真表示基本条件必填") Map<String, Boolean> selectionInputs,
        @JsonInclude(JsonInclude.Include.NON_NULL) @JsonProperty(access = JsonProperty.Access.READ_ONLY) @Schema(description = "运行页列表是否联动候选") Boolean selectionForList) {

    @Schema(description = "同实体字段条件，分录逐行计算")
    public record Condition(
            @Schema(description = "条件字段标识") String fieldId,
            @Schema(description = "比较运算，等于、不等于、为空、非空或包含") String operator,
            @Schema(description = "比较值，多选使用单个成员") Object value) {
    }

    @Schema(description = "受控引用属性与固定文本或同行字段比较")
    public record Filter(
            @Schema(description = "候选记录的标识、编码、名称、任职关系或已选择的单头属性") String attribute,
            @Schema(description = "等于、包含或前缀匹配") String operator,
            @Schema(description = "固定筛选值") String value,
            @Schema(description = "提供筛选值的同实体字段标识") String fieldId) {
    }
}
