package sm.domain.sys.development.appworkspace.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceNavigationEntity;

@Mapper
public interface WorkspaceNavigationMapper extends BaseMapper<WorkspaceNavigationEntity> {
    @Select("SELECT * FROM t_sys_workspace_navigation WHERE app_id=#{appId}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    WorkspaceNavigationEntity draft(long appId);

    @Select("SELECT id FROM t_sys_domain WHERE enabled AND id=(SELECT domain_id FROM t_sys_app WHERE id=#{appId}) FOR SHARE")
    Long lockDomain(long appId);

    @Select("SELECT domain_id FROM t_sys_app WHERE id=#{appId} FOR UPDATE")
    Long lockApp(long appId);

    @Select("""
            SELECT feature.id, feature.visible, feature.feature_key AS number, feature.feature_key, coalesce(feature.custom_name,feature.default_name) AS name,
                CASE WHEN page.kind='BILL' THEN page.object_key END AS bill_object_key,
                CASE WHEN page.kind='BILL' THEN page.name END AS bill_name,
                CASE WHEN page.kind='REPORT' THEN page.object_key END AS report_key,
                CASE WHEN page.kind='REPORT' THEN page.name END AS report_name
            FROM t_sys_feature feature
            LEFT JOIN v_sys_published_page page ON page.feature_id=feature.id AND feature.feature_key=replace(page.object_key,'.','/')
            WHERE feature.app_id=#{appId} ORDER BY feature.id
            """)
    List<MenuReferenceVO> features(long appId);

    @Select("""
            SELECT permission.id, permission.number, permission.name, permission.app_id IS NOT NULL AS app_level,
                EXISTS(SELECT 1 FROM t_sys_role_perms assignment WHERE assignment.permission_id=permission.id) AS assigned
            FROM t_sys_permission permission
            LEFT JOIN t_sys_feature feature ON feature.id=permission.feature_id
            WHERE permission.app_id=#{appId} OR feature.app_id=#{appId} ORDER BY permission.id
            """)
    List<MenuReferenceVO> permissions(long appId);

    record Usage(Long menuId, Integer total) {
    }

    @Select("""
            SELECT menu.id AS menu_id, count(*)::integer AS total FROM t_sys_user_home_quick_launch launch
            JOIN t_sys_menu menu ON menu.id=launch.menu_id WHERE menu.app_id=#{appId} GROUP BY menu.id
            """)
    List<Usage> usage(long appId);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM t_sys_menu menu JOIN t_sys_role_perms assignment ON menu.permission_id=assignment.permission_id
                LEFT JOIN t_sys_menu parent ON parent.id=menu.parent_id AND parent.app_id=menu.app_id
                WHERE menu.app_id=#{appId} AND menu.level=1 AND menu.enabled
                    AND (menu.parent_id=0 OR parent.level=0 AND parent.enabled))
            """)
    boolean hasRole(long appId);
}
