package sm.domain.sys.base.sysparam.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.sysparam.model.entity.SysParamEntity;
import sm.domain.sys.base.sysparam.model.form.SysParamListForm;
import sm.domain.sys.base.sysparam.model.vo.SysParamFeatureVO;
import sm.domain.sys.base.sysparam.model.vo.SysParamVO;
import sm.system.query.ListSqlQuery;

/**
 * @author Chekfu
 */
@Mapper
public interface SysParamMapper extends BaseMapper<SysParamEntity> {
    List<SysParamFeatureVO> selectDirectory();

    Page<SysParamFeatureVO> selectFeaturePage(Page<SysParamFeatureVO> page, @Param("form") SysParamListForm form);

    Page<SysParamVO> selectListPage(Page<SysParamVO> page, @Param("form") SysParamListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    // 同一事务内重复检查开关也需读库，避免复用 MyBatis 会话缓存。
    @Select("SELECT value FROM t_sys_param WHERE number = #{number}")
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    String selectCurrentValue(@Param("number") String number);
}
