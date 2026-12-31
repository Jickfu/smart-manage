package sm.domain.sys.base.domain.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.domain.model.entity.DomainEntity;

@Mapper
public interface DomainMapper extends BaseMapper<DomainEntity> {
    @Select("""
        <script>
        SELECT id,enabled FROM t_sys_domain WHERE id IN
        <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
        ORDER BY id FOR UPDATE
        </script>
        """)
    List<DomainEntity> lockStatuses(@Param("ids") List<Long> ids);
}
