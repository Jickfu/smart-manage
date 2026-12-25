package sm.domain.demo.office.travel.converter;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import sm.domain.demo.office.travel.model.entity.ExpenseEntity;
import sm.domain.demo.office.travel.model.entity.TravelCostEntity;
import sm.domain.demo.office.travel.model.entity.TravelEntity;
import sm.domain.demo.office.travel.model.vo.ExpenseDetailVO;
import sm.domain.demo.office.travel.model.vo.TravelCostVO;
import sm.domain.demo.office.travel.model.vo.TravelDetailVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface TravelConverter {
    @Mapping(target = "orgName", ignore = true)
    @Mapping(target = "applicantName", ignore = true)
    @Mapping(target = "progress", ignore = true)
    @Mapping(target = "entries", ignore = true)
    TravelDetailVO toDetailVO(TravelEntity entity);

    @Mapping(target = "orgName", ignore = true)
    @Mapping(target = "applicantName", ignore = true)
    @Mapping(target = "entries", ignore = true)
    @Mapping(target = "attachments", ignore = true)
    ExpenseDetailVO toDetailVO(ExpenseEntity entity);

    TravelCostVO toCostVO(TravelCostEntity entity);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "number", ignore = true)
    @Mapping(target = "billStatus", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "sourceId", source = "id")
    @Mapping(target = "sourceNumber", source = "number")
    @Mapping(target = "sourceInstanceId", source = "currentInstanceId")
    @Mapping(target = "triggerId", ignore = true)
    @Mapping(target = "actualAmount", ignore = true)
    @Mapping(target = "createTime", ignore = true)
    @Mapping(target = "updateTime", ignore = true)
    @Mapping(target = "createUser", ignore = true)
    @Mapping(target = "updateUser", ignore = true)
    ExpenseEntity toExpense(TravelEntity entity);
}
