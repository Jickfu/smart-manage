package sm.domain.sys.development.billconversion.controller;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.model.vo.ConversionPageVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionVO;
import sm.domain.sys.development.billconversion.model.vo.DrawOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billconversion.model.vo.PushRelationVO;
import sm.domain.sys.development.billconversion.model.vo.SimulationVO;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.infrastructure.json.JsonConfig;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversionResponseTests {
    @Test
    void idsRoundTripAsStringsAndPaginationAndVersionsStayNumeric() {
        // 平台的 Long 序列化器不覆盖原始 long。用超过浏览器安全整数范围的奇数检查实际 JSON 类型。
        var builder = JsonMapper.builder();
        new JsonConfig().customizer().customize(builder);
        var mapper = builder.build();
        long id = Long.MAX_VALUE;
        String expected = Long.toString(id);
        var date = LocalDate.of(2026, 1, 1);
        var rule = new ConversionVO(id, "transfer", "单据转换", 2, 1, true, "test.office.source", "test.office.target", 1, 1, null, null, null, null);
        var page = new ConversionPageVO(1, List.of(rule), List.of());
        var sources = new BillPage(1, List.of(new BillPage.Item(id, 0, "SRC", date, "B")));
        var constants = new BillReferencePage(1, List.of(new BillReferencePage.Item(id, "AREA", "地区", Map.of())));
        for (var response : List.of(page, sources, constants)) {
            var node = mapper.readTree(mapper.writeValueAsString(response));
            assertEquals(expected, node.at("/records/0/id").stringValue());
            assertTrue(node.get("total").isNumber());
        }
        var detail = mapper.readTree(mapper.writeValueAsString(rule));
        assertTrue(detail.get("version").isNumber());
        assertEquals(id, mapper.readValue(detail.toString(), ConversionVO.class).id());

        var reference = new BillDocument.Reference(id, "AREA", "地区");
        var candidate = new BillDocument.Data(Map.of("area", expected), Map.of("area", List.of(reference)));
        var trace = new ConversionTraceVO("items", "area", 1, List.of(id), "来源行", expected);
        var result = new SimulationVO("PASSED", List.of(), List.of(), List.of(trace), date, candidate, Map.of());
        var simulation = mapper.readTree(mapper.writeValueAsString(result));
        assertEquals(expected, simulation.at("/head/references/area/0/id").stringValue());
        assertEquals(expected, simulation.at("/traces/0/sourceRowIds/0").stringValue());
        var option = new PushOptionVO(id, 2, "费用下推", "test.office.target", "目标", false, true, List.of());
        assertEquals(expected, mapper.readTree(mapper.writeValueAsString(option)).get("ruleId").stringValue());
        var draw = mapper.readTree(mapper.writeValueAsString(new DrawOptionVO(id, 2, "费用下推", "expense", "test.office.source", "来源")));
        assertEquals(expected, draw.get("ruleId").stringValue());
        assertTrue(draw.get("publishedVersion").isNumber());
        var receipt = new PushReceiptVO(option.targetKey(), option.targetName(), id, "T001", true, false);
        assertEquals(expected, mapper.readTree(mapper.writeValueAsString(receipt)).get("id").stringValue());
        var links = List.of(new PushRelationVO.Row("源分录", id, "目标分录", id, false, "2.5", "3.000001"));
        var relation = new PushRelationVO("DOWNSTREAM", option.targetKey(), option.targetName(), id, "T001", true, false, option.name(), 2, date.atStartOfDay(), links, id);
        var downstream = mapper.readTree(mapper.writeValueAsString(relation));
        assertEquals(expected, downstream.get("id").stringValue());
        assertEquals(expected, downstream.at("/rows/0/sourceRowId").stringValue());
        assertEquals(expected, downstream.at("/rows/0/targetRowId").stringValue());
        assertEquals("2.5", downstream.at("/rows/0/quantity").stringValue());
        assertEquals("3.000001", downstream.at("/rows/0/originalQuantity").stringValue());
        assertTrue(downstream.get("publishedVersion").isNumber());
    }
}
