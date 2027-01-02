package sm.domain.demo.office;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillExecuteForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillExecutionVO.Phase;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class TravelActionPostgresTests extends TravelSolutionFixture {
    private static final String COMMANDS = """
            [{"id":"normalize","name":"整理费用说明","enabled":true,"operation":"custom","positions":["edit"],
              "handler":"normalizeText.v1","bindings":{"text":"travelHead_departure"},
              "steps":[
                {"id":"reason","entityId":"travelHead","handler":"assignText.v1",
                 "inputs":{"value":{"kind":"LITERAL","literal":"  现场走访  "}},"outputs":{"value":"travelHead_reason"}},
                {"id":"clean","entityId":"travelCosts","handler":"normalizeText.v1",
                 "inputs":{"text":{"kind":"FIELD","source":"travelCosts_item"}},"outputs":{}},
                {"id":"copy","entityId":"travelCosts","handler":"assignText.v1",
                 "inputs":{"value":{"kind":"OUTPUT","source":"clean.text"}},"outputs":{"value":"travelCosts_notes"}}
              ]}]
            """;

    @Test
    void upgradedDraftRunsServicesPerExpenseAndKeepsTheOriginalSavePlugins() throws IOException {
        String sample = Files.readString(Path.of("docs", "office", "travel.bill.json"));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(sample, false);
            var runtime = context.getBean(BillRuntimeService.class);
            var day = LocalDate.of(2030, 5, 1);
            var draft = travelDraft(day, Map.of("departure", "上海   浦东"));
            // 沿用样板已授权的费用项目和完整行输入，只有费用日期由新增默认值提供。
            var costs = List.of("上海   高铁", "杭州   地铁").stream().map(item -> {
                var values = new LinkedHashMap<>(draft.entries().get("costs").getFirst());
                values.put("item", item);
                values.put("amount", "123.44");
                return new BillSaveForm.Row(null, values);
            }).toList();
            long id = Long.parseLong(runtime.save(new BillSaveForm(SOURCE, 1, 1L, null, null, day, draft.values(), Map.of("costs", costs), UUID.randomUUID())));
            var original = runtime.detail(new BillCommandForm(SOURCE, 1, id, null));

            // 只对测试库里的原设计副本新增服务，保留样板的保存插件、字段身份与已存在的两行费用。
            var designs = context.getBean(BillDesignService.class);
            var prior = designs.detail(new BillDesignForm(SOURCE, null, null));
            var model = json.readTree(sample).required("definition").asObject();
            model.put("workflowEnabled", false);
            model.set("commands", json.readTree(COMMANDS));
            var saved = designs.save(new BillDesignForm(SOURCE, prior.version(), json.treeToValue(model, BillDefinitionForm.class), null, null, null, null, 11));
            designs.publish(new BillDesignForm(SOURCE, saved.version(), null));
            var query = new BillCommandForm(SOURCE, 2, id, null);
            var command = new BillExecuteForm(SOURCE, 2, 1L, id, original.version(), "normalize");
            var preview = runtime.previewAction(command);
            assertThat(preview.changes()).filteredOn(change -> change.position() != null)
                    .extracting(change -> change.value()).containsExactly("上海 高铁", "杭州 地铁");
            assertThat(runtime.detail(query).entries()).isEqualTo(original.entries());
            assertThat(designs.recentExecutions(Map.of(SOURCE, 2))).isEmpty();

            runtime.execute(command);
            var result = runtime.detail(query);
            assertThat(result.number()).isEqualTo(original.number());
            assertThat(result.version()).isEqualTo(original.version() + 1);
            assertThat(result.values()).containsEntry("departure", "上海 浦东").containsEntry("reason", "现场走访").containsEntry("estimatedAmount", "246.88");
            assertThat(result.entries().get("costs")).extracting(BillRecordVO.Row::id)
                    .containsExactlyElementsOf(original.entries().get("costs").stream().map(BillRecordVO.Row::id).toList());
            assertThat(result.entries().get("costs")).extracting(row -> row.values().get("notes")).containsExactly("上海 高铁", "杭州 地铁");
            assertThat(designs.recentExecutions(Map.of(SOURCE, 2))).singleElement().satisfies(execution -> {
                assertThat(execution.phases()).allMatch(Phase::success).extracting(Phase::binding)
                        .contains("command:normalize", "reason", "clean", "copy", "saveTrim", "saveDates", "saveAmount");
                assertThat(execution.phases()).filteredOn(phase -> List.of("clean", "copy").contains(phase.binding()))
                        .extracting(Phase::calls).containsExactly(2, 2);
                assertThat(json.writeValueAsString(execution)).doesNotContain("现场走访", "上海 高铁", "杭州 地铁");
            });
        });
    }
}
