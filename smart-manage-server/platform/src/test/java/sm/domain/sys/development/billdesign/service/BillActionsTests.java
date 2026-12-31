package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillFormPlugin;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BillActionsTests {
    static final String MODEL = """
            {"objectKey":"sys.base.travel_commands","name":"差旅申请",
             "entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_travel_commands","fields":[
               {"id":"field","key":"reason","column":"reason","name":"事由","type":"TEXT"}]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
               {"id":"reasonInput","type":"Field","fieldId":"field"}]}]},
             "operations":["save","submit","delete"],"listFields":["field"],"plugins":[],
             "commands":[{"id":"trim","name":"整理事由","enabled":true,"operation":"custom","positions":["edit","list","row"],
                "handler":"normalizeText.v1","bindings":{"text":"field"},"enabledWhen":{"fieldId":"field","operator":"CONTAINS","value":"出差  "}}]}
            """;
    private final BillActions actions = new BillActions(List.of());
    private final JsonMapper json = JsonMapper.builder().build();

    private BillDefinitionForm read(String text) {
        return json.readValue(text, BillDefinitionForm.class);
    }

    @Test
    void commandAndPageRespectFieldGrantsEvenWhenTheOperationItselfIsGranted() {
        var model = read(MODEL);
        var operation = model.commands().getFirst();
        var record = new BillRecordVO(4L, 6, "单号", LocalDate.of(2030, 1, 1), "A", Map.of("reason", "出差   申请"), Map.of());
        for (var policy : List.of(new BillFieldAccess(Set.of("field"), Set.of()), new BillFieldAccess(Set.of(), Set.of("field")))) {
            var access = new BillRuntimeReader.Access(model, 1, 2L, 3L, List.of("save", operation.permission()), policy);
            var page = BillPageProjection.page(access, actions);
            assertThat(page.commands()).isEmpty();
            assertThatThrownBy(() -> actions.apply(access, record, operation, List.of())).isInstanceOf(BizException.class);
            assertThat(BillFieldSecurity.project(access, record).values().containsKey("reason")).isEqualTo(policy.readable("field"));
        }
    }

    @Test
    void commandSeesOnlyDeclaredFieldsAndCannotReplaceProtectedValues() {
        var model = read(MODEL);
        BillChecks.publish(model);
        var operation = model.commands().getFirst();
        var access = new BillRuntimeReader.Access(model, 1, 2L, 3L, List.of("save", operation.permission()), BillFieldAccess.UNRESTRICTED);
        var source = new BillRecordVO(4L, 6, "单号", LocalDate.of(2030, 1, 1), "A", Map.of("reason", "   出差   申请   "), Map.of());
        var changed = actions.apply(access, source, operation, List.of());
        assertThat(changed.values()).containsEntry("reason", "出差 申请");
        assertThat(changed.id()).isEqualTo(4L);
        assertThat(changed.version()).isEqualTo(6);
        assertThat(changed.expectedOrgId()).isEqualTo(3L);
        assertThat(source.values()).containsEntry("reason", "   出差   申请   ");
        assertThatThrownBy(() -> actions.apply(access, source, operation, List.of("field"))).isInstanceOf(BizException.class);
        var normalized = new BillRecordVO(4L, 7, "单号", source.bizDate(), "A", changed.values(), Map.of());
        assertThatThrownBy(() -> actions.apply(access, normalized, operation, List.of())).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> actions.validate(read(MODEL.replace("normalizeText.v1", "missing.v2")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> actions.validate(read(MODEL.replace("TEXT", "DATE")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> BillChecks.draft(read(MODEL.replace("custom", "save")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> BillChecks.draft(read(MODEL.replace("trim", "constructor")))).isInstanceOf(BizException.class);
    }

    @Test
    void commandProjectionAndEventsAreScopedToTheOwner() {
        var model = read(MODEL);
        assertThat(BillPageProjection.page(model).commands()).isEmpty();
        var page = BillPageProjection.page(model, List.of("command_trim"));
        assertThat(json.writeValueAsString(page.commands())).contains("整理事由").doesNotContain("normalizeText", "bindings");
        assertThat(BillPageProjection.approval(model).commands()).isNull();
        assertThat(BillPageProjection.page(read(MODEL.replace("true", "false")), List.of("command_trim")).commands()).isEmpty();
        assertThat(BillFormPlugin.extended("form.beforeCopyRow")).isTrue();
        assertThat(BillFormPlugin.extended("list.beforeOperation")).isTrue();
        assertThat(BillFormPlugin.extended("list.beforeQuery")).isFalse();
        String plugin = """
                "plugins":[{"id":"check","event":"form.beforeOperation","key":"requireFormValue","enabled":true,"bindings":{"source":"field"}}]
                """;
        String event = MODEL.replace("\"plugins\":[]", plugin);
        BillChecks.draft(read(event));
        new BillPlugins(List.of(), List.of(), List.of()).validate(read(event));
        assertThatThrownBy(() -> BillChecks.draft(read(event.replace("beforeOperation", "beforeUpload")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> BillChecks.draft(read(event.replace("beforeOperation", "beforeCopyRow")))).isInstanceOf(BizException.class);
        assertThatThrownBy(() -> BillChecks.draft(read(event.replace("beforeOperation", "afterReference")))).isInstanceOf(BizException.class);
    }
}
