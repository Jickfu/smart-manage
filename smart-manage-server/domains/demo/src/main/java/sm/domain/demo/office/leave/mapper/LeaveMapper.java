package sm.domain.demo.office.leave.mapper;

import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.SelectProvider;

import sm.domain.demo.office.common.model.vo.OfficeApplicationSummaryVO;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;

@Mapper
public interface LeaveMapper extends BaseMapper<LeaveEntity> {
    @SelectProvider(type = LeaveReferenceSql.class, method = "select")
    List<Map<String, Object>> selectReferences(Page<Map<String, Object>> page, @Param(Constants.WRAPPER) LambdaQueryWrapper<LeaveEntity> scope,
            @Param("ref") BillObjectRef ref, @Param("query") BillReferenceQuery query, @Param("ids") Long[] ids);

    // 条件只由服务端的数据范围构造，两个状态在同一快照内统计。
    @Select("""
            SELECT count(*) FILTER (WHERE bill_status = 'A') AS saved,
                   count(*) FILTER (WHERE bill_status = 'B') AS submitted
            FROM t_demo_leave ${ew.customSqlSegment}
            """)
    OfficeApplicationSummaryVO selectHomeSummary(@Param(Constants.WRAPPER) LambdaQueryWrapper<LeaveEntity> scope);

    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(CAST(#{requestId} AS text), 731905))")
    Integer lockSubmission(@Param("requestId") String requestId);
}
