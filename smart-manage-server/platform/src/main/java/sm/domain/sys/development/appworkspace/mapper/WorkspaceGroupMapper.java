package sm.domain.sys.development.appworkspace.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.appworkspace.model.entity.WorkspaceGroupEntity;

@Mapper
public interface WorkspaceGroupMapper extends BaseMapper<WorkspaceGroupEntity> {
    record Membership(String resourceId, long groupId) {
    }

    @Select("SELECT resource_id,group_id FROM t_sys_workspace_member WHERE app_id=#{appId} AND kind=#{kind}")
    List<Membership> memberships(@Param("appId") long appId, @Param("kind") String kind);

    @Select("SELECT group_id FROM t_sys_workspace_member WHERE app_id=#{appId} AND kind=#{kind} AND resource_id=#{resourceId}")
    Long membership(@Param("appId") long appId, @Param("kind") String kind, @Param("resourceId") String resourceId);

    @Select("SELECT EXISTS (SELECT 1 FROM t_sys_workspace_member WHERE app_id=#{appId} AND group_id=#{groupId})")
    boolean containsMembers(@Param("appId") long appId, @Param("groupId") long groupId);

    @Insert("INSERT INTO t_sys_workspace_member(app_id,kind,resource_id,group_id) VALUES (#{appId},#{kind},#{resourceId},#{groupId})")
    int assign(@Param("appId") long appId, @Param("kind") String kind, @Param("resourceId") String resourceId, @Param("groupId") long groupId);

    @Delete("DELETE FROM t_sys_workspace_member WHERE kind=#{kind} AND resource_id=#{resourceId}")
    int remove(@Param("kind") String kind, @Param("resourceId") String resourceId);
}
