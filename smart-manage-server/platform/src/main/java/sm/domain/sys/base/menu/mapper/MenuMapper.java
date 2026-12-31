package sm.domain.sys.base.menu.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.vo.MenuAppInfoVO;
import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;

/**
 * @author Chekfu
 */
@Mapper
public interface MenuMapper extends BaseMapper<MenuEntity> {
    @Select("SELECT * FROM t_sys_menu WHERE app_id=#{appId} ORDER BY id FOR UPDATE")
    List<MenuEntity> lockForArrangement(long appId);

    List<MenuEntity> selectForUpdate(@Param("ids") List<Long> ids);

    Page<MenuReferenceVO> selectAppOptions(Page<MenuReferenceVO> page, @Param("form") MenuOptionForm form);

    Page<MenuReferenceVO> selectFeatureOptions(Page<MenuReferenceVO> page, @Param("form") MenuOptionForm form);

    Page<MenuReferenceVO> selectPermissionOptions(Page<MenuReferenceVO> page, @Param("form") MenuOptionForm form);

    Page<MenuReferenceVO> selectParentOptions(Page<MenuReferenceVO> page, @Param("form") MenuOptionForm form);

    MenuAppInfoVO selectAppInfo(Long appId);

    List<MenuEntity> selectUserMenus(@Param("userId") Long userId,
            @Param("orgId") Long orgId,
            @Param("appId") Long appId,
            @Param("admin") boolean admin);

    record BillPage(Long featureId, String objectKey, String name) {
    }

    @Select("""
            SELECT a.feature_id, a.object_key, b.name FROM t_sys_bill_design a
            JOIN t_sys_bill_release b ON b.design_id = a.id AND b.published_version = a.published_version
            JOIN t_sys_feature c ON c.id = a.feature_id AND c.feature_key = replace(a.object_key, '.', '/')
            WHERE c.app_id = #{appId}
            """)
    List<BillPage> publishedPages(Long appId);

    @Select("""
            SELECT feature.id FROM t_sys_feature feature
             WHERE feature.id=#{featureId} AND EXISTS (
                 SELECT 1 FROM t_sys_bill_design design WHERE design.feature_id=feature.id AND design.published_version IS NOT NULL
             ) FOR UPDATE
            """)
    Long lockPublishedFeature(long featureId);

    @Select("""
            SELECT EXISTS (
                SELECT 1 FROM t_sys_menu original JOIN t_sys_feature feature ON original.feature_id=feature.id
                WHERE original.id=#{id} AND original.target_type='INTERNAL_PAGE' AND original.component=feature.feature_key
                  AND original.path='/' || feature.feature_key AND NOT EXISTS (
                      SELECT 1 FROM t_sys_menu other WHERE other.id!=original.id AND other.feature_id=feature.id
                        AND other.target_type='INTERNAL_PAGE' AND other.component=feature.feature_key AND other.path='/' || feature.feature_key
                  )
            )
            """)
    boolean lastBillEntry(long id);

    int updateAllColumns(MenuEntity entity);

    int updateEnabled(@Param("menus") List<MenuEntity> menus, @Param("enabled") boolean enabled,
            @Param("updateTime") LocalDateTime updateTime, @Param("updateUser") Long updateUser);
}
