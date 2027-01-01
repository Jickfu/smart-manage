package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

/**
 * 报表和首页按当前身份读取已发布的设计单据单头。调用方在可写事务内先核对报表本身的权限，
 * 仅传入已发布的指标定义；单据模块独立核对列表授权、字段、数据范围和固定条件。
 */
public interface BillStatistics {
    /** 按 STATUS 或 MONTH 分组。空状态列表不额外限制状态，省略数值字段时只计单据数。 */
    record Spec(String objectKey, int version, String fieldId, String fieldType, Integer scale, String grouping, List<String> statuses) {
        public Spec {
            statuses = List.copyOf(statuses);
        }
    }

    /** 起止日期均包含在内。用户指定的状态只能在报表原有范围内进一步筛选。 */
    record Filter(LocalDate startDate, LocalDate endDate, String status) {
    }

    /** 分组键为单据状态编码或业务月份 yyyy-MM。无数值指标或没有非空值时合计为 null。 */
    record Group(String key, long count, String total) {
    }

    record Summary(long count, String total, List<Group> groups, boolean workflow) {
        public Summary {
            groups = List.copyOf(groups);
        }
    }

    /** 仅包含列表摘要和已授权指标。打开单据仍须由单据详情重新核权。 */
    record Row(@JsonFormat(shape = JsonFormat.Shape.STRING) long id, String number, LocalDate bizDate, String status, String value) {
    }

    record Page(long total, List<Row> rows) {
        public Page {
            rows = List.copyOf(rows);
        }
    }

    /** 首页展示前仅核验访问与指标定义，不读取业务数据。 */
    void authorize(Spec spec);

    Summary query(Spec spec, Filter filter);

    Page details(Spec spec, Filter filter, String groupKey, int pageNum, int pageSize);
}
