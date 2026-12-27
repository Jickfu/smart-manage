package sm.domain.sys.base.menu.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.form.MenuOptionForm;
import sm.domain.sys.base.menu.model.vo.MenuAppInfoVO;
import sm.domain.sys.base.menu.model.vo.MenuReferenceVO;

/**
 * @author Chekfu
 */
@Mapper
public interface MenuMapper extends BaseMapper<MenuEntity> {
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

    int updateAllColumns(MenuEntity entity);

    int updateEnabled(@Param("menus") List<MenuEntity> menus, @Param("enabled") boolean enabled,
            @Param("updateTime") LocalDateTime updateTime, @Param("updateUser") Long updateUser);
}
