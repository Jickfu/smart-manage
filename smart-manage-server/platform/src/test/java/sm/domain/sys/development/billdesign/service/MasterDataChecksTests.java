package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.MasterDataSpec;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MasterDataChecksTests {
    static BillDefinitionForm model(String structure, String scope, List<String> lookup) {
        var fields = List.of(new Field("title", "name", "名称", "TEXT", "name", true, 100, null, null, null, null, null, null, null),
                new Field("rate", "rate", "差旅标准", "DECIMAL", "rate", false, null, 16, 2, null, null, null, null, null),
                new Field("note", "note", "内部备注", "TEXT", "note", false, 100, null, null, null, null, null, null, null));
        return new BillDefinitionForm("sys.base.city", "城市", List.of(new Section("header", "head", "城市", "t_sys_verify_city", fields)),
                null, List.of("title"), List.of("save", "enable", "disable"), List.of(), null, false,
                new MasterDataSpec(structure, scope, null, lookup));
    }

    @Test
    void lookupColumnsExposeLabelsForPublicEnumValues() {
        var choice = new BillDefinitionForm.Choice("H", "住宿", true);
        var type = new Field("type", "type", "类型", "ENUM", "type", false, null, null, null, null, List.of(choice), null, null, null);
        var city = model("FLAT", "ORGANIZATION", List.of("type"));
        var head = city.entities().getFirst();
        var fields = new ArrayList<>(head.fields());
        fields.add(type);
        var section = new Section(head.id(), head.key(), head.name(), head.tableName(), fields);
        var model = new BillDefinitionForm(city.objectKey(), city.name(), List.of(section), null, city.listFields(), city.operations(), List.of(), null, false, city.masterData());
        var access = new BillRuntimeReader.Access(model, 1, 66, 2, List.of("reference"), BillFieldAccess.UNRESTRICTED);
        var view = new MasterDataLookup(null, null, null).view(access, false);
        assertThat(view.columns()).singleElement().satisfies(column -> {
            assertThat(column.id()).isEqualTo("field:type");
            assertThat(column.options()).containsExactly(new BillDescriptor.Choice("H", "住宿", true));
        });
    }

    @Test
    void documentAndObjectDescriptorsPreserveDistinctKinds() {
        var json = JsonMapper.builder().build();
        var codec = new BillDefinitionCodec(json);
        var city = model("TREE", "GLOBAL", List.of("rate"));
        var bill = BillListTests.definition(false, false, List.of());
        var stored = codec.write(city);
        assertThat(json.readTree(stored).path("schemaVersion").intValue()).isEqualTo(3);
        assertThat(codec.read(stored)).isEqualTo(city);
        assertThat(codec.write(bill)).doesNotContain("masterData").contains("\"schemaVersion\":2");
        assertThat(codec.read(codec.write(bill))).isEqualTo(bill);
        assertThatThrownBy(() -> codec.read(stored.replace("\"schemaVersion\":3", "\"schemaVersion\":2"))).isInstanceOf(BizException.class);
        var descriptor = BillDescriptors.published(city, 2);
        assertThat(descriptor.operations()).containsExactly(BillDescriptor.Operation.REFERENCE);
        assertThat(descriptor.fields()).extracting(BillDescriptor.Field::key).containsExactly("name", "rate");
        assertThat(descriptor.fields()).noneMatch(BillDescriptor.Field::writable);
        assertThat(BillDescriptors.published(bill, 1).fields().getFirst().writable()).isTrue();
        var maintenance = BillPageProjection.page(city);
        assertThat(maintenance.operations()).contains("save");
        assertThat(maintenance.entities().getFirst().fields()).extracting(BillRuntimeVO.Field::key).containsExactly("name", "rate", "note");
        assertThat(json.writeValueAsString(descriptor)).contains("\"objectKind\":\"MASTER_DATA\"").doesNotContain("note");
    }

    @Test
    void onlyPublishedPropertiesAndCompatibleSelectionModesCanBeBound() {
        var city = model("TREE", "GLOBAL", List.of("rate"));
        var descriptor = BillDescriptors.published(city, 2);
        MasterDataChecks.validate(city, true);
        var leaf = new BillObjectRef(city.objectKey(), 1, "title", List.of(new BillObjectRef.Property("field:rate", "额度", "DECIMAL")), true);
        BillObjectRefChecks.validate(leaf, descriptor);
        for (String id : Set.of("field:note", "billStatus", "bizDate")) {
            var ref = new BillObjectRef(city.objectKey(), 2, null, List.of(new BillObjectRef.Property(id, "无权限", "bizDate".equals(id) ? "DATE" : "TEXT")));
            assertThatThrownBy(() -> BillObjectRefChecks.validate(ref, descriptor)).isInstanceOf(BizException.class);
        }
        var flat = model("FLAT", "GLOBAL", List.of("rate"));
        assertThatThrownBy(() -> BillObjectRefChecks.validate(leaf, BillDescriptors.published(flat, 1))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> MasterDataChecks.compatible(city, flat)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> MasterDataChecks.compatible(city, model("TREE", "ORGANIZATION", List.of("rate")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> MasterDataChecks.validate(model("TREE", "GLOBAL", List.of("title")), true)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> MasterDataChecks.validate(model("GROUPED", "GLOBAL", List.of()), true)).isInstanceOf(BizException.class);
    }
}
