package sm.domain.sys.base.permission.model.vo;

import java.time.LocalDateTime;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import sm.domain.sys.base.common.model.vo.ReferenceVO;

/**
 * 权限详情 VO
 *
 * @author Chekfu
 */
@Data
@Schema(description = "权限详情")
public class PermissionDetailVO {

    @Schema(description = "ID")
    private Long id;

    @Schema(description = "乐观锁版本号")
    private Integer version;

    @Schema(description = "名称")
    private String name;

    @Schema(description = "编码")
    private String number;

    @Schema(description = "定义来源，SYSTEM 系统内置、CUSTOM 自定义")
    private String source;

    @Schema(description = "是否已被菜单或角色引用，引用期间禁止调整归属")
    private boolean referenced;

    @Schema(description = "应用信息，功能级权限由功能推导")
    private ReferenceVO app;

    @Schema(description = "所属功能信息")
    private ReferenceVO feature;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;

    @Schema(description = "创建人")
    private Long createUser;

    @Schema(description = "修改人")
    private Long updateUser;
}
