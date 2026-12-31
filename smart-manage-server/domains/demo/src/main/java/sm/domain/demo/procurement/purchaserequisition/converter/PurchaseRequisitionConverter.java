package sm.domain.demo.procurement.purchaserequisition.converter;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntryEntity;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionDetailVO;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionEntryVO;
import sm.domain.demo.procurement.purchaserequisition.model.vo.PurchaseRequisitionListVO;
import sm.infrastructure.mapping.SmMapperConfig;

/** 采购申请纯字段转换器，不承担聚合查询和业务规则。 */
@Mapper(config = SmMapperConfig.class)
public interface PurchaseRequisitionConverter {

    /** 业务对象读取、草稿准备和变更通知共享同一份公开字段投影。 */
    static Map<String, Object> headerValues(PurchaseRequisitionEntity bill) {
        var values = new LinkedHashMap<String, Object>();
        values.put("subject", bill.getSubject());
        values.put("requiredDate", Objects.toString(bill.getRequiredDate(), null));
        values.put("reason", bill.getReason());
        return values;
    }

    PurchaseRequisitionListVO toListVO(PurchaseRequisitionEntity entity);

    @Mapping(target = "entries", ignore = true)
    @Mapping(target = "attachments", ignore = true)
    PurchaseRequisitionDetailVO toDetailVO(PurchaseRequisitionEntity entity);

    PurchaseRequisitionEntryVO toEntryVO(PurchaseRequisitionEntryEntity entity);
}
