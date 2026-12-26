package sm.domain.sys.monitor.cache.model.form;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import sm.system.form.PageForm;

/**
 * 缓存条目统一分页查询条件。
 */
@Schema(description = "缓存条目查询输入表单")
@Data
@EqualsAndHashCode(callSuper = true)
public class CacheEntryListForm extends PageForm {
    @Schema(description = "按物理键或缓存名称模糊查询的关键字，与 logicalKey 互斥")
    private String keyword;
    // 省略标识表示主动浏览，显式传空不能使精确查询扩大为整类扫描。
    @JsonSetter(nulls = Nulls.FAIL)
    @Schema(description = "完整逻辑键，仅 CACHE 范围的用户 ID 和分类编码支持，区分大小写，浏览时省略，不允许显式 null")
    private String logicalKey;
    @Schema(description = "缓存查询范围：ALL 全部、APPLICATION 应用、CACHE 指定缓存、INFRASTRUCTURE 基础设施；未指定时为 ALL")
    private String scopeType;
    @Schema(description = "受控缓存资源标识")
    private String resourceKey;
}
