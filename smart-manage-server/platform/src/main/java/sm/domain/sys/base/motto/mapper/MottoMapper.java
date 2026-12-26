package sm.domain.sys.base.motto.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.motto.model.entity.MottoEntity;
import sm.domain.sys.base.motto.model.form.MottoListForm;
import sm.domain.sys.base.motto.model.vo.MottoPeriodCountVO;
import sm.domain.sys.base.motto.model.vo.MottoVO;
import sm.system.query.ListSqlQuery;

@Mapper
public interface MottoMapper extends BaseMapper<MottoEntity> {
    Page<MottoVO> selectListPage(Page<MottoVO> page,
            @Param("form") MottoListForm form, @Param("listQuery") ListSqlQuery listQuery);

    List<MottoPeriodCountVO> selectPeriodCounts();

    String selectRandomContent(@Param("period") String period);
}
