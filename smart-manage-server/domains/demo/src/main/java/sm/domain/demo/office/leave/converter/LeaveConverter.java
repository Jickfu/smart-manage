package sm.domain.demo.office.leave.converter;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.vo.LeaveDetailVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface LeaveConverter {
    @Mapping(target = "orgName", ignore = true)
    @Mapping(target = "applicantName", ignore = true)
    @Mapping(target = "progress", ignore = true)
    @Mapping(target = "entries", ignore = true)
    @Mapping(target = "attachments", ignore = true)
    @Mapping(target = "retainedAttachmentIds", ignore = true)
    LeaveDetailVO toDetailVO(LeaveEntity entity);
}
