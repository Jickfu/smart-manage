package sm.domain.sys.base.basicdata.mapper;

import java.time.LocalDateTime;
import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.basicdata.model.entity.BasicDataItemEntity;
import sm.domain.sys.base.basicdata.model.form.BasicDataListForm;
import sm.domain.sys.base.basicdata.model.vo.BasicDataListVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataOptionVO;
import sm.system.query.ListSqlQuery;

@Mapper
public interface BasicDataItemMapper extends BaseMapper<BasicDataItemEntity> {
    record Leaf(Long id, Long parentId, String number, String name, String numberPath, String namePath, String parentNumber) {
    }

    record PathUpdate(boolean tooLong, long expected, long updated) {
    }

    long countList(@Param("form") BasicDataListForm form, @Param("listQuery") ListSqlQuery listQuery);

    List<BasicDataListVO> selectListPage(@Param("form") BasicDataListForm form,
            @Param("listQuery") ListSqlQuery listQuery, @Param("offset") long offset);

    List<BasicDataOptionVO> selectParentOptions(@Param("categoryId") Long categoryId, @Param("excludeId") Long excludeId);

    List<Leaf> selectEffectiveLeaves(@Param("categoryId") Long categoryId);

    int updateEnabled(@Param("items") List<BasicDataItemEntity> items, @Param("enabled") boolean enabled,
            @Param("updateTime") LocalDateTime updateTime, @Param("updateUser") Long updateUser);

    PathUpdate refreshDescendantPaths(@Param("root") BasicDataItemEntity root,
            @Param("numberLimit") int numberLimit, @Param("nameLimit") int nameLimit);
}
