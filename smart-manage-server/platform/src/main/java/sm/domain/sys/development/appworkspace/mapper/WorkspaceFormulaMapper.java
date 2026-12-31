package sm.domain.sys.development.appworkspace.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.development.appworkspace.model.entity.WorkspaceFormulaEntity;

@Mapper
public interface WorkspaceFormulaMapper extends BaseMapper<WorkspaceFormulaEntity> {
    @Select("SELECT COALESCE(MAX(revision),0) FROM t_sys_workspace_formula WHERE number=#{number}")
    int latest(@Param("number") String number);
}
