package sm.domain.sys.development.appworkspace.model.vo;

import java.util.List;
import java.util.Map;
import java.util.Set;

import io.swagger.v3.oas.annotations.media.Schema;

import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceMenuForm;

@Schema(description = "应用菜单编排上下文")
public record WorkspaceMenusVO(
        @Schema(description = "运行目录版本") String baseline,
        @Schema(description = "ID") Long id,
        @Schema(description = "草稿版本") Integer version,
        @Schema(description = "保存后目录已变化") boolean stale,
        @Schema(description = "已应用的完整菜单") List<WorkspaceMenuForm> live,
        @Schema(description = "待应用的菜单") List<WorkspaceMenuForm> draft,
        @Schema(description = "菜单功能及业务对象显示信息") List<MenuReferenceVO> features,
        @Schema(description = "入口权限显示信息") List<MenuReferenceVO> permissions,
        @Schema(description = "当前方案安装快照中的菜单标识") Set<Long> installedMenuIds,
        @Schema(description = "按菜单ID统计快速发起引用数") Map<Long, Integer> quickLaunchCounts) {
}
