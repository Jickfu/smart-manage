package sm.domain.demo.procurement.purchaserequisition.mapper;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.demo.procurement.purchaserequisition.model.entity.PurchaseRequisitionEntity;
import sm.system.datascope.DataScope;

@Mapper
public interface PurchaseRequisitionMapper extends BaseMapper<PurchaseRequisitionEntity> {
    /** 单据写入与正式附件维护共用同一行锁，等待后以最新状态、归属和版本为准。 */
    @Options(useCache = false, flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT * FROM t_demo_purchase_requisition WHERE id = #{id} FOR UPDATE")
    PurchaseRequisitionEntity selectForUpdate(@Param("id") Long id);

    List<Map<String, Object>> selectStatusCounts(@Param("scope") DataScope scope);
}
