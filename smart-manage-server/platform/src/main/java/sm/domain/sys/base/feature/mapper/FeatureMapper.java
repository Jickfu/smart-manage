package sm.domain.sys.base.feature.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import sm.domain.sys.base.feature.contract.FeaturePath;
import sm.domain.sys.base.feature.model.entity.FeatureEntity;
import sm.domain.sys.base.feature.model.form.FeatureListForm;
import sm.domain.sys.base.feature.model.vo.FeatureCatalogVO;
import sm.domain.sys.base.feature.model.vo.FeatureVO;
import sm.system.query.ListSqlQuery;

@Mapper
public interface FeatureMapper extends BaseMapper<FeatureEntity> {
    FeatureEntity selectForShare(@Param("id") Long id);

    Boolean selectVisibilityForShare(@Param("featureKey") String featureKey);

    List<FeatureCatalogVO> selectCatalog();

    Page<FeatureVO> selectListPage(Page<FeatureVO> page, @Param("form") FeatureListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    FeatureVO selectDetailById(@Param("id") Long id);

    List<FeatureVO> selectAllVisible();

    List<FeaturePath> selectPaths(@Param("keys") Set<String> keys, @Param("visibleOnly") boolean visibleOnly);
}
