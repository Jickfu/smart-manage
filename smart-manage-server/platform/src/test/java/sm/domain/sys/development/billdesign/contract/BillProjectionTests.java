package sm.domain.sys.development.billdesign.contract;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BillProjectionTests {
    @Test
    void showsMultiChoiceLabelsInSelectionOrderIncludingRetiredOptions() {
        var options = List.of(new BillDescriptor.Choice("TICKET", "行程单", true), new BillDescriptor.Choice("INVOICE", "发票", false));
        var field = new BillDescriptor.Field("vouchers", "vouchers", "凭证", "MULTI_ENUM", null, null, options, true, false, null, null, null, null, false);
        var data = new BillDocument.Data(Map.of("vouchers", List.of("INVOICE", "TICKET")), Map.of());
        assertThat(BillProjection.text(data, field)).isEqualTo("发票、行程单");
    }
}
