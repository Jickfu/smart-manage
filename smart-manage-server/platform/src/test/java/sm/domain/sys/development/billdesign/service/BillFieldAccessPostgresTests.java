package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm.Grant;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class BillFieldAccessPostgresTests extends BillConversionFixture {
    private static final String KEY = "sys.base.project_budget";
    private static final String MODEL = """
            {"definition":{"objectKey":"sys.base.project_budget","name":"项目预算","operations":["save"],"plugins":[],
             "entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_project_budget","fields":[
              {"id":"project","key":"title","name":"项目","type":"TEXT","column":"title"},
              {"id":"confidential","key":"memo","name":"内部说明","type":"TEXT","column":"memo"},
              {"id":"calculated","key":"summary","name":"摘要","type":"TEXT","column":"summary"}]},
              {"id":"items","key":"items","name":"预算","tableName":"t_sys_project_budget_item","fields":[
              {"id":"cost","key":"amount","name":"预算金额","type":"INTEGER","column":"amount"},
              {"id":"content","key":"title","name":"用途","type":"TEXT","column":"title"}]}],
             "rules":[{"id":"derive","name":"生成摘要","targetId":"calculated","action":"ASSIGN","enabled":true,"match":"ALL",
              "conditions":[],"whenTrue":{"kind":"FIELD","fieldId":"confidential"}}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
              {"id":"field1","type":"Field","fieldId":"project"},{"id":"field2","type":"Field","fieldId":"confidential"},
              {"id":"field3","type":"Field","fieldId":"calculated"}]},
              {"id":"grid","type":"EntryTable","entityId":"items","children":[
              {"id":"field4","type":"Field","fieldId":"cost"},{"id":"field5","type":"Field","fieldId":"content"}]}]},
             "listFields":["project","confidential"],"listView":{"columns":[{"id":"title","path":"project"},
              {"id":"memo","path":"confidential","sortable":true},{"id":"summary","path":"calculated"}],
              "quick":["project","confidential"],"common":["confidential"],"advanced":[],"fixedFilters":[],"defaultFilters":[],"sortId":"memo","sortOrder":"ASC"}}}
            """;

    @Override
    protected void registerProviders() {
        // 平台独立装配，不需要可选领域。
    }

    @Test
    void permissionsFollowEffectiveRolesAndStayRestrictedWhenTheLastRoleIsRemoved() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(MODEL, false);
            var permissions = context.getBean(BillFieldAccessService.class);
            assertThat(permissions.detail(KEY).version()).isZero();
            assertThat(permissions.forUser(KEY, 1, 1).writable("confidential")).isTrue();
            jdbc.update("INSERT INTO t_sys_role (id,name,number) VALUES (94121,'读取预算','budget_view'),(94122,'维护预算','budget_edit')");
            jdbc.update("INSERT INTO t_sys_user_role (id,user_id,org_id,role_id) VALUES (94121,1,1,94121),(94122,1,1,94122)");
            var update = new BillFieldAccessForm(KEY, 1, 0, List.of(new Grant("confidential", List.of(94121L), List.of(94122L))));
            var saved = permissions.save(update);
            assertThat(saved.version()).isOne();
            assertThat(saved.fields().get(1).readers()).containsExactly(94121L);
            assertThat(saved.fields().get(1).writers()).containsExactly(94122L);
            assertThat(permissions.forUser(KEY, 1, 1).writable("confidential")).isTrue();
            assertThat(permissions.forUser(KEY, 2, 1).readable("confidential")).isFalse();
            jdbc.update("DELETE FROM t_sys_user_role WHERE id=94122");
            var current = permissions.forUser(KEY, 1, 1);
            assertThat(current.writable("confidential")).isFalse();
            assertThat(current.readable("confidential")).isTrue();
            jdbc.update("DELETE FROM t_sys_user_role WHERE id=94121");
            jdbc.update("DELETE FROM t_sys_role WHERE id IN (94121,94122)");
            assertThat(permissions.detail(KEY).fields().get(1).managed()).isTrue();
            assertThat(permissions.forUser(KEY, 1, 1).hidden()).containsExactlyInAnyOrder("confidential", "calculated");
            assertThatThrownBy(() -> permissions.save(update)).isInstanceOf(BizException.class);
        });
    }

    @Test
    void hiddenConditionSourcesUseTheLockedRowAndRejectSilentlyDiscardedEdits() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var model = MODEL.replace("\"id\":\"project\",", """
                    "id":"project","rules":{"visibleWhen":{"fieldId":"confidential","operator":"EQ","value":"公开"},
                    "requiredWhen":{"fieldId":"confidential","operator":"EQ","value":"公开"}},
                    """).replace("\"id\":\"content\",", """
                    "id":"content","rules":{"visibleWhen":{"fieldId":"cost","operator":"NE","value":"0"},
                    "readOnlyWhen":{"fieldId":"cost","operator":"EQ","value":"100"}},
                    """);
            publishDesign(model, false);
            var bills = context.getBean(BillRuntimeService.class);
            var date = LocalDate.of(2030, 2, 1);
            var original = new BillSaveForm(KEY, 1, 1L, null, null, date, Map.of("title", "杭州", "memo", "公开"),
                    Map.of("items", List.of(new BillSaveForm.Row(null, Map.of("title", "住宿", "amount", "580")),
                            new BillSaveForm.Row(null, Map.of("title", "交通", "amount", "90")))));
            long id = Long.parseLong(bills.save(original));
            var request = new BillCommandForm(KEY, 1, id, null);
            var saved = bills.detail(request);
            var rows = saved.entries().get("items");
            var first = rows.getFirst();
            var second = rows.getLast();
            // 能看到条件来源的人员切换显隐时，仍沿用原有的隐藏还原行为。
            bills.save(new BillSaveForm(KEY, 1, 1L, id, saved.version(), date, saved.values(),
                    Map.of("items", List.of(new BillSaveForm.Row(first.id(), Map.of("title", "已隐藏", "amount", "0")),
                            new BillSaveForm.Row(second.id(), Map.of("title", "交通", "amount", "100"))))));
            context.getBean(BillFieldAccessService.class).save(new BillFieldAccessForm(KEY, 1, 0,
                    List.of(new Grant("confidential", List.of(), List.of()), new Grant("cost", List.of(), List.of()))));
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:project_budget:listPage", "sys:base:project_budget:detail", "sys:base:project_budget:save"));
            var hidden = new BillSaveForm.Row(first.id(), Map.of("title", "住宿"));
            var locked = new BillSaveForm.Row(second.id(), Map.of("title", "交通"));
            var edit = new BillSaveForm(KEY, 1, 1L, id, bills.detail(request).version(), date, Map.of("title", "苏州"), Map.of("items", List.of(locked, hidden)));
            bills.save(edit);
            var latest = bills.detail(request);
            assertThat(latest.values()).containsOnly(Map.entry("title", "苏州"));
            var next = new BillSaveForm(KEY, 1, 1L, id, latest.version(), date, edit.values(), edit.entries());
            var blank = new HashMap<String, Object>();
            blank.put("title", null);
            assertThatThrownBy(() -> bills.save(next.withData(blank, next.entries()))).isInstanceOf(BizException.class).hasMessageContaining("项目必填");
            assertThatThrownBy(() -> bills.save(next.withData(next.values(), Map.of("items", List.of(locked, new BillSaveForm.Row(first.id(), Map.of("title", "修订")))))))
                    .isInstanceOf(BizException.class).hasMessageContaining("用途当前不可修改");
            assertThatThrownBy(() -> bills.save(next.withData(next.values(), Map.of("items", List.of(hidden, new BillSaveForm.Row(second.id(), Map.of("title", "修订")))))))
                    .isInstanceOf(BizException.class).hasMessageContaining("用途当前隐藏或只读");
            var fresh = new BillSaveForm(KEY, 1, 1L, null, null, date, Map.of("title", "新项目"), Map.of("items", List.of()));
            assertThatThrownBy(() -> bills.save(fresh)).isInstanceOf(BizException.class).hasMessageContaining("项目当前不可修改");
        });
    }

    @Test
    void restrictsReadQueriesAndBusinessSnapshotsWhilePreservingHeadAndEntryValuesOnSave() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(MODEL, false);
            var permissions = context.getBean(BillFieldAccessService.class);
            var bills = context.getBean(BillRuntimeService.class);
            var date = LocalDate.of(2030, 2, 1);
            var original = new BillSaveForm(KEY, 1, 1L, null, null, date, Map.of("title", "杭州实施", "memo", "合同单价"),
                    Map.of("items", List.of(new BillSaveForm.Row(null, Map.of("title", "住宿", "amount", "580")))), UUID.randomUUID());
            long id = Long.parseLong(bills.save(original));
            var request = new BillCommandForm(KEY, 1, id, null);
            permissions.save(new BillFieldAccessForm(KEY, 1, 0, List.of(new Grant("confidential", List.of(), List.of()), new Grant("cost", List.of(), List.of()))));
            assertThat(bills.detail(request).values()).containsEntry("summary", "合同单价");
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:project_budget:listPage", "sys:base:project_budget:detail", "sys:base:project_budget:save"));
            var definition = bills.definition(request).definition();
            assertThat(definition.rules()).isEmpty();
            assertThat(definition.listView().quick()).containsExactly("project");
            assertThat(definition.listView().sortId()).isNull();
            assertThat(definition.listView().common()).isEmpty();
            assertThat(definition.entities().getFirst().fields().get(1).access()).isEqualTo("HIDDEN");
            var list = new BillListForm();
            list.setObjectKey(KEY);
            list.setPublishedVersion(1);
            list.setKeyword("合同单价");
            assertThat(bills.listPage(list).getTotal()).isZero();
            list.setKeyword("杭州实施");
            assertThat(bills.listPage(list).getRecords().getFirst().values()).containsOnlyKeys("title");
            var detail = bills.detail(request);
            assertThat(detail.values()).containsOnlyKeys("title");
            var row = detail.entries().get("items").getFirst();
            assertThat(row.values()).containsOnlyKeys("title");
            var snapshot = context.getBean(BillObjectGateway.class).lockSource(KEY, 1, id);
            assertThat(snapshot.head().values()).containsOnlyKeys("title");
            assertThat(snapshot.entries().get("items").getFirst().data().values()).containsOnlyKeys("title");
            var editable = new BillSaveForm(KEY, 1, 1L, id, detail.version(), date, Map.of("title", "苏州实施"),
                    Map.of("items", List.of(new BillSaveForm.Row(row.id(), Map.of("title", "交通")))));
            bills.save(editable);
            var updated = bills.detail(request);
            var next = new BillSaveForm(KEY, 1, 1L, id, updated.version(), date, editable.values(), editable.entries());
            list.setFilters("[{\"field\":\"confidential\",\"operator\":\"EQ\",\"value\":\"合同单价\"}]");
            assertThatThrownBy(() -> bills.listPage(list)).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> bills.save(next.withData(Map.of("title", "修改", "memo", "伪造"), next.entries()))).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> bills.save(next.withData(next.values(), Map.of("items", List.of())))).isInstanceOf(BizException.class);
            assertThatThrownBy(() -> bills.save(next.withData(next.values(), Map.of("items", List.of(new BillSaveForm.Row(row.id(), Map.of("title", "交通", "amount", "1"))))))).isInstanceOf(BizException.class);
            when(user.isAdministrator()).thenReturn(true);
            var stored = bills.detail(request);
            assertThat(stored.values()).containsEntry("title", "苏州实施").containsEntry("memo", "合同单价");
            assertThat(stored.entries().get("items").getFirst().values()).containsEntry("title", "交通").containsEntry("amount", "580");
        });
    }
}
