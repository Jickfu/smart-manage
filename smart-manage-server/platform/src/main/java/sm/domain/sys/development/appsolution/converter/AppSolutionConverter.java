package sm.domain.sys.development.appsolution.converter;

import org.mapstruct.Mapper;

import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.vo.SolutionVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface AppSolutionConverter {
    SolutionVO toVO(AppSolutionEntity entity);
}
