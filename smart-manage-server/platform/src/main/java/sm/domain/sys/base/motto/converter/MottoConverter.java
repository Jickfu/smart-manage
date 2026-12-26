package sm.domain.sys.base.motto.converter;

import org.mapstruct.Mapper;

import sm.domain.sys.base.motto.model.entity.MottoEntity;
import sm.domain.sys.base.motto.model.vo.MottoVO;

@Mapper(componentModel = "spring")
public interface MottoConverter {
    MottoVO toVO(MottoEntity entity);
}
