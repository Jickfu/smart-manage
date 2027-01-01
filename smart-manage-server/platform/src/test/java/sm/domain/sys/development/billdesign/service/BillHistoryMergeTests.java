package sm.domain.sys.development.billdesign.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillHistoryMergeTests {
    private final JsonMapper json = JsonMapper.builder().build();
    private static final String MODEL = """
            {"objectKey":"demo.office.trip","name":"行程","operations":["save","submit"],"plugins":[],
             "entities":[{"id":"head","key":"head","name":"基本信息","tableName":"t_demo_trip","fields":[
                {"id":"city","key":"city","name":"地点","column":"city","type":"TEXT","maxLength":200},
                {"id":"days","key":"days","name":"天数","column":"days","type":"INTEGER"}]}],
             "layout":{"id":"root","type":"Flex","children":[
                {"id":"panel","type":"FieldPanel","title":"申请信息","children":[
                    {"id":"place","type":"Field","fieldId":"city","width":180},
                    {"id":"length","type":"Field","fieldId":"days","input":{"step":"1"}}]},
                {"id":"other","type":"FieldPanel","children":[]}]},
             "listFields":["city","days"],"listView":{"columns":[{"id":"c1","path":"city"},{"id":"c2","path":"days"}],
                "quick":[],"common":[],"advanced":[],"fixedFilters":[],"defaultFilters":[]}}
            """;

    @Test
    void picksOnlyRequestedPropertiesAndProtectsSecurityBindingsAndPhysicalNames() {
        var base = read(MODEL);
        var draft = read(MODEL.replace("申请信息", "新标题").replace("天数", "预计天数"));
        var old = read(MODEL.replace("申请信息", "原始标题").replace("地点", "目的地")
                .replace("\"width\":180", "\"width\":140").replace("\"step\":\"1\"", "\"step\":\"5\",\"suffix\":\"天\"")
                .replace("t_demo_trip", "t_demo_older").replace("\"maxLength\":200", "\"maxLength\":50")
                .replace("\"plugins\":[]", "\"plugins\":[{\"id\":\"old\",\"key\":\"retired\"}]")
                .replace("\"fixedFilters\":[]", "\"fixedFilters\":[{\"path\":\"days\",\"operator\":\"EQ\",\"values\":[\"1\"]}]"));
        var preview = new BillHistoryMerge(json, List.of());
        assertThat(preview.compare(base, draft, old)).isEqualTo(draft);
        assertThat(preview.changes()).extracting(BillHistoryVO.Change::path).containsExactlyInAnyOrder(
                "entities[head].fields[city].name", "layout[panel].title", "layout[place].width", "layout[length].input.suffix");
        assertThat(preview.changes()).filteredOn(item -> "CONFLICT".equals(item.action())).extracting(BillHistoryVO.Change::path)
                .containsExactly("layout[panel].title");
        var chosen = new BillHistoryMerge(json, List.of("layout[panel].title", "layout[length].input.suffix")).compare(base, draft, old);
        assertThat(chosen).isEqualTo(read(MODEL.replace("申请信息", "原始标题").replace("天数", "预计天数")
                .replace("\"step\":\"1\"", "\"step\":\"1\",\"suffix\":\"天\"")));
        for (String path : List.of("plugins", "entities[head].fields[city].maxLength", "layout[length].input.step", "listView.fixedFilters", "layout[unknown].title")) {
            assertThatThrownBy(() -> new BillHistoryMerge(json, List.of(path)).compare(base, draft, old)).isInstanceOf(BizException.class);
        }
    }

    @Test
    void movesControlsByIdentityAndPreservesLocalColumnsAndStyles() {
        var base = read(MODEL);
        String place = "{\"id\":\"place\",\"type\":\"Field\",\"fieldId\":\"city\",\"width\":180}";
        String first = "{\"id\":\"c1\",\"path\":\"city\"}";
        String last = "{\"id\":\"c2\",\"path\":\"days\"}";
        var draft = read(MODEL.replace("\"width\":180", "\"width\":260").replace(first, first + ",{\"id\":\"extra\",\"path\":\"number\"}"));
        var old = read(MODEL.replace(place + ",", "").replace("\"children\":[]", "\"children\":[" + place + "]")
                .replace(first + "," + last, last + "," + first));
        var merge = new BillHistoryMerge(json, List.of("layout[place].@parent", "listView.columns.@order"));
        var result = merge.compare(base, draft, old);
        assertThat(merge.changes()).filteredOn(item -> item.path().endsWith(".@parent")).extracting(BillHistoryVO.Change::base)
                .containsExactly("申请信息（panel）");
        assertThat(merge.changes()).filteredOn(item -> item.path().endsWith(".@order")).extracting(BillHistoryVO.Change::incoming)
                .containsExactly("天数 → 地点");
        var panels = result.layout().children();
        assertThat(panels.getFirst().children()).extracting(BillDefinitionForm.Control::id).containsExactly("length");
        assertThat(panels.getLast().children()).singleElement().satisfies(control -> {
            assertThat(control.id()).isEqualTo("place");
            assertThat(control.width()).isEqualTo(260);
        });
        assertThat(result.listView().columns()).extracting(BillListView.Column::id).containsExactly("c2", "c1", "extra");
    }

    @Test
    void rejectsReboundControlsDuplicateChoicesAndForeignSnapshots() {
        var base = read(MODEL);
        var old = read(MODEL.replace("\"width\":180", "\"width\":300"));
        var draft = read(MODEL.replace("\"fieldId\":\"city\"", "\"fieldId\":\"different\""));
        String path = "layout[place].width";
        assertThatThrownBy(() -> new BillHistoryMerge(json, List.of(path)).compare(base, draft, old)).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> new BillHistoryMerge(json, List.of(path, path))).isInstanceOf(BizException.class);
        var foreign = read(MODEL.replace("demo.office.trip", "demo.office.expense"));
        assertThatThrownBy(() -> new BillHistoryMerge(json, List.of()).compare(base, draft, foreign)).isInstanceOf(BizException.class);
    }

    private BillDefinitionForm read(String source) {
        return json.readValue(source, BillDefinitionForm.class);
    }
}
