package sm.domain.sys.development.report.controller;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillStatistics;
import sm.domain.sys.development.report.contract.ReportDefinition;
import sm.domain.sys.development.report.model.form.ReportForms;
import sm.domain.sys.development.report.model.vo.ReportDesignVO;
import sm.domain.sys.development.report.model.vo.ReportQueryVO;
import sm.infrastructure.json.JsonConfig;
import sm.system.response.PageData;

import static org.assertj.core.api.Assertions.assertThat;

class ReportResponseTests {
    @Test
    void preservesExactNumbersAcrossDesignSummaryAndDetail() {
        var builder = JsonMapper.builder();
        new JsonConfig().customizer().customize(builder);
        var mapper = builder.build();
        var definition = new ReportDefinition("demo.travel.summary", "报销统计", "demo.travel.expense", 1, "actual", "DECIMAL", 2, "元", "MONTH", List.of(), "YEAR");
        var saved = new ReportDesignVO(Long.MAX_VALUE, 4, 2, true, definition, null);
        var design = mapper.valueToTree(saved);
        assertThat(design.path("id").stringValue()).isEqualTo(Long.toString(Long.MAX_VALUE));
        assertThat(design.path("version").isNumber()).isTrue();
        var command = new ReportForms.Save(Long.MAX_VALUE, 4, definition, null);
        assertThat(mapper.readValue(mapper.writeValueAsString(command), ReportForms.Save.class)).isEqualTo(command);
        var date = LocalDate.of(2026, 3, 31);
        var amount = "9007199254740993.40";
        var summary = new BillStatistics.Summary(1, amount, List.of(new BillStatistics.Group("2026-03", 1, amount)), false);
        var result = mapper.valueToTree(new ReportQueryVO(definition, 2, date, date, summary));
        assertThat(result.path("startDate").stringValue()).isEqualTo("2026-03-31");
        assertThat(result.path("summary").path("count").isNumber()).isTrue();
        assertThat(result.path("summary").path("groups").get(0).path("total").stringValue()).isEqualTo(amount);
        var row = new BillStatistics.Row(Long.MAX_VALUE, "BX001", date, "A", amount);
        var page = mapper.valueToTree(PageData.of(1, 1, 10, List.of(row)));
        assertThat(page.path("total").isNumber()).isTrue();
        assertThat(page.path("records").get(0).path("id").stringValue()).isEqualTo(Long.toString(Long.MAX_VALUE));
        assertThat(page.path("records").get(0).path("value").stringValue()).isEqualTo(amount);
    }
}
