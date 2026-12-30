package sm.domain.sys.development.appsolution.converter;

import org.mapstruct.Mapper;

import sm.domain.sys.development.appsolution.model.entity.SolutionCandidateEntity;
import sm.domain.sys.development.appsolution.model.vo.SolutionCandidateVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface SolutionCandidateConverter {
    SolutionCandidateVO toVO(SolutionCandidateEntity candidate);
}
