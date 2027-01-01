package sm.domain.sys.base.app.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.model.form.AppListForm;
import sm.domain.sys.base.app.model.vo.AppDetailVO;
import sm.domain.sys.base.app.model.vo.AppListVO;
import sm.domain.sys.base.app.model.vo.AppVO;
import sm.domain.sys.base.app.model.vo.DomainAppRowVO;
import sm.system.query.ListSqlQuery;

@Mapper
public interface AppMapper extends BaseMapper<AppEntity> {
    AppEntity selectForUpdate(Long id);

    @Select("SELECT id FROM t_sys_app WHERE id=#{id} FOR KEY SHARE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    Long lockReference(long id);

    boolean hasPageDesign(String appNumber);

    boolean hasWorkspaceGroup(Long appId);

    @Select("SELECT number FROM t_sys_domain WHERE id=#{domainId} AND enabled FOR SHARE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE, useCache = false)
    String lockActiveDomain(long domainId);

    boolean anyManaged(@Param("ids") List<Long> ids);

    @Insert("INSERT INTO t_sys_app_development(app_id, lineage) VALUES (#{appId}, #{lineage})")
    int register(@Param("appId") long appId, @Param("lineage") String lineage);

    int countAppsWithLockedEntry(@Param("ids") List<Long> ids);

    @Select("""
            SELECT EXISTS(SELECT 1 FROM t_sys_app_development WHERE app_id=#{appId} AND (first_online_time IS NOT NULL OR lineage IS NOT NULL))
                OR EXISTS(SELECT 1 FROM t_sys_workspace_navigation WHERE app_id=#{appId})
                OR EXISTS(SELECT 1 FROM t_sys_app_solution WHERE split_part(application,'.',2)=#{number})
                OR EXISTS(SELECT 1 FROM t_sys_app_solution_run WHERE split_part(application,'.',2)=#{number} AND status IN ('SUCCESS','UNCHANGED'))
            """)
    boolean hasCatalogUse(@Param("appId") long appId, @Param("number") String number);

    record StatusDomain(Long id, String number, boolean enabled) {
    }

    record StatusApp(Long id, Long domainId, String number, boolean enabled, int version, Integer developmentVersion) {
    }

    List<StatusDomain> lockStatusDomains(@Param("ids") List<Long> ids);

    List<StatusApp> lockStatusApps(@Param("ids") List<Long> ids);

    @Update("""
            UPDATE t_sys_app_development SET first_online_time=coalesce(first_online_time,now()),version=version+1
            WHERE app_id=#{appId} AND version=#{version}
            """)
    int markOnline(@Param("appId") long appId, @Param("version") int version);

    @Update("""
            UPDATE t_sys_app SET enabled=#{enabled},version=version+1,update_time=now(),update_user=#{userId}
            WHERE id=#{id} AND version=#{version}
            """)
    int changeStatus(@Param("id") long id, @Param("version") int version, @Param("enabled") boolean enabled, @Param("userId") long userId);

    Page<AppListVO> selectListPage(Page<AppListVO> page, @Param("form") AppListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    AppDetailVO selectDetailById(Long id);

    List<DomainAppRowVO> selectUserDomainApps(@Param("userId") Long userId, @Param("orgId") Long orgId);

    List<DomainAppRowVO> selectDomainApps(@Param("enabledOnly") boolean enabledOnly);

    AppVO selectAppByNumber(@Param("appNumber") String appNumber);

    AppVO selectUserAppByNumber(@Param("userId") Long userId, @Param("orgId") Long orgId,
            @Param("appNumber") String appNumber);
}
