package sm.domain.sys.development.billdesign.contract;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonFormat;

/** 查询只包含已授权单头摘要，读取字段和明细必须另外获得整单读取授权。 */
public record BillPage(long total, List<Item> records) {
    public BillPage {
        records = List.copyOf(records);
    }

    public record Item(@JsonFormat(shape = JsonFormat.Shape.STRING) long id, int version, String number, LocalDate bizDate, String billStatus) {
    }
}
