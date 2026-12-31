package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;
import sm.system.exception.BizException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BillDeliveryDefinitionTests {
    private static final String MODEL = """
            {"objectKey":"verify.office.request","name":"申请","operations":["save"],"listFields":["person"],"plugins":[],
             "listView":{"columns":[{"id":"personCol","path":"person"}],"quick":[],"common":["person"],"advanced":[],"fixedFilters":[],"defaultFilters":[]},
             "entities":[{"id":"header","key":"head","name":"单头","tableName":"t_verify_request","fields":[
                 {"id":"person","key":"applicant","column":"applicant_id","name":"申请人","type":"USER","rules":{"defaultSource":"USER"}},
                 {"id":"topic","key":"subject","column":"subject","name":"摘要","type":"TEXT","rules":{"defaultValue":"123"}}
             ]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                 {"id":"personInput","type":"Field","fieldId":"person"},{"id":"topicInput","type":"Field","fieldId":"topic"}]}]}}
            """;

    @Test
    void distinguishesLocalReferenceIdsFromDynamicExpressionsAndPlainText() {
        var model = BillDeliveryDefinition.read(MODEL);
        assertEquals(model, BillDeliveryDefinition.read(BillDeliveryDefinition.write(model)));
        assertEquals("123", model.entities().getFirst().fields().getLast().rules().defaultValue());
        reject(MODEL.replace("\"defaultSource\":\"USER\"", "\"defaultValue\":\"123\""), "固定默认值");
        reject(MODEL.replace("\"defaultSource\":\"USER\"", "\"filter\":{\"attribute\":\"id\",\"operator\":\"EQ\",\"value\":\"123\"}"), "引用过滤");
        reject(MODEL.replace("\"defaultValue\":\"123\"", "\"visibleWhen\":{\"fieldId\":\"person\",\"operator\":\"EQ\",\"value\":\"123\"}"), "显示条件");
        String ids = "[{\"path\":\"person\",\"operator\":\"IN\",\"values\":[\"123\"]}]";
        reject(MODEL.replace("\"fixedFilters\":[]", "\"fixedFilters\":" + ids), "列表固定条件");
        reject(MODEL.replace("\"defaultFilters\":[]", "\"defaultFilters\":" + ids), "列表默认条件");
        reject(MODEL.replace("\"type\":\"USER\",\"rules\":{\"defaultSource\":\"USER\"}",
                "\"type\":\"MULTI_REFERENCE\",\"target\":\"USER\",\"rules\":{\"defaultValue\":[\"123\"]}"), "固定默认值");
    }

    @Test
    void refusesUnknownOrDuplicatedFieldsInsteadOfDiscardingTheirContents() {
        reject(MODEL.replace("\"plugins\":[]", "\"plugins\":[],\"unsupported\":true"), "格式错误");
        reject(MODEL.replace("\"plugins\":[]", "\"plugins\":[],\"plugins\":[]"), "格式错误");
        reject(MODEL + "{}", "格式错误");
    }

    @Test
    void rebindingUsesLocalRevisionWithoutDroppingTheLeafRestrictionOrChangingLegacyJson() {
        String key = "verify.office.region";
        String reference = "\"type\":\"REFERENCE\",\"target\":\"BILL\",\"objectRef\":{\"objectKey\":\"" + key + "\",\"version\":8,\"properties\":[]";
        var legacy = MODEL.replace("\"type\":\"USER\",\"rules\":{\"defaultSource\":\"USER\"}", reference + "}");
        var original = BillDeliveryDefinition.write(BillDeliveryDefinition.read(legacy));
        assertFalse(original.contains("\"masterData\""));
        assertFalse(original.contains("\"leafOnly\""));
        var restricted = BillDeliveryDefinition.read(legacy.replace(reference, reference + ",\"leafOnly\":true"));
        var tree = new MasterDataSpec("TREE", "ORGANIZATION", null, List.of());
        var target = new BillDescriptor(key, "区域", 2, "METADATA", List.of(), List.of(), List.of(BillDescriptor.Operation.REFERENCE), tree);
        var bound = BillDeliveryDefinition.bind(restricted, Map.of(key, target));
        var ref = BillDeliveryDefinition.read(BillDeliveryDefinition.write(bound)).entities().getFirst().fields().getFirst().objectRef();
        assertEquals(2, ref.version());
        assertEquals(Boolean.TRUE, ref.leafOnly());
        BillObjectRefChecks.validate(ref, target);
    }

    @Test
    void rejectsIncompatibleCodeObjectInsteadOfRewritingItsVersion() {
        String key = "verify.office.order";
        var model = BillDeliveryDefinition.read(MODEL.replace("\"type\":\"USER\",\"rules\":{\"defaultSource\":\"USER\"}",
                "\"type\":\"REFERENCE\",\"target\":\"BILL\",\"objectRef\":{\"objectKey\":\"" + key + "\",\"version\":8,\"properties\":[]}"));
        var target = new BillDescriptor(key, "订单", 1, "CODE", List.of(), List.of(), List.of(BillDescriptor.Operation.REFERENCE));
        var bound = BillDeliveryDefinition.bind(model, Map.of(key, target));
        var ref = bound.entities().getFirst().fields().getFirst().objectRef();
        assertEquals(8, ref.version());
        assertThrows(BizException.class, () -> BillObjectRefChecks.validate(ref, target));
        var spec = new MasterDataSpec("FLAT", "GLOBAL", null, List.of());
        var codeMaster = new BillDescriptor(key, "代码资料", 2, "CODE", List.of(), List.of(), List.of(BillDescriptor.Operation.REFERENCE), spec);
        var unchanged = BillDeliveryDefinition.bind(model, Map.of(key, codeMaster)).entities().getFirst().fields().getFirst().objectRef();
        assertEquals(8, unchanged.version());
        assertThrows(BizException.class, () -> BillObjectRefChecks.validate(unchanged, codeMaster));
    }

    private static void reject(String definition, String location) {
        var failure = assertThrows(BizException.class, () -> BillDeliveryDefinition.read(definition));
        assertTrue(failure.getMessage().contains(location), failure.getMessage());
    }
}
