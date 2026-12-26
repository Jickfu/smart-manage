package sm.domain.demo.office.travel.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

import sm.domain.demo.office.travel.model.entity.ExpenseEntity;

@Mapper
public interface ExpenseMapper extends BaseMapper<ExpenseEntity> {

}
