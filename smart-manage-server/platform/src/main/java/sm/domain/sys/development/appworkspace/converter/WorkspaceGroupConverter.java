package sm.domain.sys.development.appworkspace.converter;

import org.mapstruct.Mapper;

import sm.domain.sys.development.appworkspace.model.entity.WorkspaceGroupEntity;
import sm.domain.sys.development.appworkspace.model.vo.WorkspaceGroupVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface WorkspaceGroupConverter {
    WorkspaceGroupVO toVO(WorkspaceGroupEntity entity);
}
