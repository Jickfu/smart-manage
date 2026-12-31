package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillOperationPlugin;
import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.MasterDataStateForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 通过正式发布、权限和业务事务验证资料维护；并发用例只提交两行独立的测试表。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MasterDataMaintenancePostgresTests extends BillConversionFixture {
    private static final String TREE = "sys.base.mdcategory";
    private static final String GROUPED = "sys.base.mditem";
    private static final String FLAT = "sys.base.mdflat";
    private static final String TEMPLATE = """
            {"schemaVersion":3,"definition":{"objectKey":"sys.base.%1$s","name":"%1$s",
             "masterData":{"structure":"%2$s","scope":"%3$s","lookupFields":[]%4$s},
             "entities":[{"id":"head","key":"head","name":"资料","tableName":"t_sys_%1$s","fields":[
                {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","required":true}%5$s]}],
             "layout":{"id":"root","type":"Flex","children":[{"id":"panel","type":"FieldPanel","children":[
                {"id":"nameInput","type":"Field","fieldId":"title"}%6$s]}]},
             "operations":["save","enable","disable"],"listFields":["title"],"plugins":[]}}
            """;
    private static final String TREE_MODEL = TEMPLATE.formatted("mdcategory", "TREE", "GLOBAL", "", "", "");
    private static final String FLAT_MODEL = TEMPLATE.formatted("mdflat", "FLAT", "ORGANIZATION", "", "", "");
    private static final String GROUPED_MODEL = TEMPLATE.formatted("mditem", "GROUPED", "ORGANIZATION", ",\"groupFieldId\":\"category\"", """
            ,{"id":"category","key":"category","column":"group","name":"分类","type":"REFERENCE","required":true,
              "target":"BILL","objectRef":{"objectKey":"sys.base.mdcategory","version":1,"properties":[]}}
            """, """
            ,{"id":"categoryInput","type":"Field","fieldId":"category"}
            """);
    private BillRuntimeService runtime;
    private final BillOperationPlugin stateObserver = mock(BillOperationPlugin.class);

    @Override
    protected void registerProviders() {
        when(stateObserver.key()).thenReturn("observeState");
        when(stateObserver.name()).thenReturn("检查资料状态");
        when(stateObserver.events()).thenReturn(List.of("enable.validate", "enable.afterWrite", "disable.validate", "disable.afterWrite"));
        when(stateObserver.parameters()).thenReturn(List.of(new BillOperationPlugin.Parameter("text", "检查名称", List.of("TEXT"))));
        context.registerBean(BillOperationPlugin.class, () -> stateObserver);
    }

    @BeforeEach
    void services() {
        runtime = context.getBean(BillRuntimeService.class);
    }

    @Test
    void statePluginsReadLockedBusinessFieldsAndRollBackAfterWriteFailures() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var bindings = new ArrayList<Map<String, Object>>();
            for (String event : stateObserver.events()) {
                bindings.add(Map.of("id", "state" + bindings.size(), "key", stateObserver.key(), "enabled", true,
                        "event", event, "bindings", Map.of("text", "title")));
            }
            String definition = FLAT_MODEL.replace("\"plugins\":[]", "\"plugins\":" + json.writeValueAsString(bindings));
            var invalid = context.getBean(BillDefinitionCodec.class).read(definition.replace("enable.validate", "enable.beforeWrite"));
            assertThatThrownBy(() -> BillChecks.draft(invalid)).isInstanceOf(BizException.class);
            publishDesign(definition, false);
            long id = save(FLAT, "A", null);
            var observed = new ArrayList<String>();
            when(stateObserver.apply(any())).thenAnswer(call -> {
                var event = call.getArgument(0, BillOperationPlugin.Invocation.class);
                assertThat(event.recordId()).isEqualTo(id);
                assertThat(event.arguments()).containsOnlyKeys("text").containsEntry("text", "资料A");
                var enabled = jdbc.queryForObject("SELECT enabled FROM public.t_sys_mdflat WHERE id=?", Boolean.class, id);
                observed.add(event.event() + "=" + enabled);
                return Map.of();
            });
            runtime.disable(state(FLAT, id, 0));
            runtime.enable(state(FLAT, id, 1));
            assertThat(observed).containsExactly("disable.validate=true", "disable.afterWrite=false", "enable.validate=false", "enable.afterWrite=true");
            doThrow(new BizException(ResultEnum.PARAM_ERROR, "写后回滚")).when(stateObserver)
                    .apply(argThat(event -> event.event().equals("disable.afterWrite")));
            var nested = new TransactionTemplate(database.transaction.getTransactionManager());
            nested.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
            assertThatThrownBy(() -> nested.executeWithoutResult(inner -> runtime.disable(state(FLAT, id, 2))))
                    .isInstanceOf(BizException.class).hasMessageContaining("写后回滚");
            var restored = runtime.detail(new BillCommandForm(FLAT, 1, id, null));
            assertThat(restored.enabled()).isTrue();
            assertThat(restored.version()).isEqualTo(2);
        });
    }

    @Test
    void flatMaintenanceSharesRecordsWithinOwnerOrganizationAndKeepsReferencePermissionIndependent() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(FLAT_MODEL, false);
            assertThat(jdbc.queryForList("SELECT number FROM t_sys_permission WHERE starts_with(number,'sys:base:mdflat:')", String.class))
                    .containsExactlyInAnyOrder("sys:base:mdflat:listPage", "sys:base:mdflat:detail", "sys:base:mdflat:save",
                            "sys:base:mdflat:enable", "sys:base:mdflat:disable", "sys:base:mdflat:reference",
                            "sys:base:mdflat:import", "sys:base:mdflat:export");
            long id = save(FLAT, "  001  ", null);
            when(user.getUserId()).thenReturn(2L);
            var detail = runtime.detail(new BillCommandForm(FLAT, 1, id, null));
            assertThat(detail.number()).isEqualTo("001");
            assertThat(detail.entries()).isEmpty();
            assertThat(detail.enabled()).isTrue();
            assertThat(detail.bizDate()).isNull();
            assertThat(detail.billStatus()).isNull();
            assertThat(detail.parentId()).isNull();
            assertThatThrownBy(() -> runtime.save(command(FLAT, "002", id, 0, null))).isInstanceOf(BizException.class).hasMessageContaining("编码");
            runtime.save(command(FLAT, "001", id, 0, null).withData(Map.of("name", "新名称"), Map.of()));
            assertThat(page(FLAT, null, true, true)).singleElement().satisfies(row -> {
                assertThat(row.number()).isEqualTo("001");
                assertThat(row.enabled()).isTrue();
                assertThat(row.values()).containsEntry("name", "新名称");
            });
            assertThatThrownBy(() -> runtime.disable(state(FLAT, id, 0))).isInstanceOf(BizException.class).hasMessageContaining("版本");
            runtime.disable(state(FLAT, id, 1));
            assertThatThrownBy(() -> runtime.save(command(FLAT, "003", id, 2, null))).isInstanceOf(BizException.class).hasMessageContaining("停用");
            assertThat(page(FLAT, null, true, true)).singleElement().satisfies(row -> assertThat(row.enabled()).isFalse());
            when(user.getOrgId()).thenReturn(2L);
            assertThat(page(FLAT, null, true, true)).isEmpty();
            assertThatThrownBy(() -> runtime.enable(state(FLAT, id, 2))).isInstanceOf(BizException.class).hasMessageContaining("当前组织");
            assertThatThrownBy(() -> runtime.detail(new BillCommandForm(FLAT, 1, id, null))).isInstanceOf(BizException.class);
            save(FLAT, "001", null);
            when(user.getOrgId()).thenReturn(1L);
            when(user.getUserId()).thenReturn(1L);
            when(user.isAdministrator()).thenReturn(false);
            var reader = context.getBean(BillRuntimeReader.class);
            grant(List.of("sys:base:mdflat:reference"));
            assertThat(reader.request(FLAT, 1, "reference").permissions()).isEmpty();
            assertThatThrownBy(() -> page(FLAT, null, true, true)).isInstanceOf(BizException.class).hasMessageContaining("无权");
            grant(List.of("sys:base:mdflat:listPage", "sys:base:mdflat:detail"));
            assertThatThrownBy(() -> reader.request(FLAT, 1, "reference")).isInstanceOf(BizException.class).hasMessageContaining("无权");
            assertThatThrownBy(() -> runtime.enable(state(FLAT, id, 2))).isInstanceOf(BizException.class).hasMessageContaining("无权");
            grant(List.of("sys:base:mdflat:listPage", "sys:base:mdflat:enable"));
            runtime.enable(state(FLAT, id, 2));
            assertThat(page(FLAT, null, true, true)).singleElement().satisfies(row -> assertThat(row.enabled()).isTrue());
        });
    }

    @Test
    void publishedReferencePreventsWithdrawingAnAttributeFromTheSharedView() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String category = TEMPLATE.formatted("mdcategory", "TREE", "GLOBAL", "", """
                    ,{"id":"memo","key":"memo","column":"memo","name":"备注","type":"TEXT","maxLength":20}
                    ,{"id":"region","key":"region","column":"region","name":"区域","type":"TEXT","maxLength":20}
                    """, """
                    ,{"id":"memoInput","type":"Field","fieldId":"memo"}
                    ,{"id":"regionInput","type":"Field","fieldId":"region"}
                    """);
            publishDesign(category.replace("\"lookupFields\":[]", "\"lookupFields\":[\"memo\",\"region\"]"), false);
            publishDesign(GROUPED_MODEL.replace("\"properties\":[]", "\"properties\":[{\"id\":\"field:region\",\"type\":\"TEXT\",\"name\":\"区域\"}]"), false);
            var designs = context.getBean(BillDesignService.class);
            var installed = designs.detail(new BillDesignForm(TREE, null, null));
            var narrower = context.getBean(BillDefinitionCodec.class).read(category);
            var saved = designs.save(new BillDesignForm(TREE, installed.version(), narrower));
            var request = new BillDesignForm(TREE, saved.version(), null);
            assertThatThrownBy(() -> designs.plan(request)).isInstanceOf(BizException.class).hasMessageContaining(GROUPED);
            assertThatThrownBy(() -> designs.publish(request)).isInstanceOf(BizException.class).hasMessageContaining("区域");
        });
    }

    @Test
    void upgradingKeepsDisabledRowsEditableAndPreservesOwnerAndBusinessIdentity() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String original = TEMPLATE.formatted("mdflat", "FLAT", "ORGANIZATION", "", """
                    ,{"id":"memo","key":"memo","column":"memo","name":"备注","type":"TEXT","maxLength":20}
                    """, """
                    ,{"id":"memoInput","type":"Field","fieldId":"memo"}
                    """);
            publishDesign(original, false);
            long id = Long.parseLong(runtime.save(new BillSaveForm(FLAT, 1, 1L, null, null, null, Map.of("name", "测试", "memo", "旧"),
                    Map.of(), null, "M", null)));
            runtime.disable(state(FLAT, id, 0));
            var codec = context.getBean(BillDefinitionCodec.class);
            var store = context.getBean(BillTableStore.class);
            var previous = codec.read(original);
            var locked = codec.read(original.replace("\"maxLength\":20", "\"maxLength\":20,\"rules\":{\"readOnly\":true,\"minLength\":4}"));
            assertThatThrownBy(() -> store.plan(previous, locked)).isInstanceOf(BizException.class).hasMessageContaining("备注");
            assertThatThrownBy(() -> store.plan(previous, codec.read(original.replace("ORGANIZATION", "GLOBAL"))))
                    .isInstanceOf(BizException.class).hasMessageContaining("使用范围");
            var designs = context.getBean(BillDesignService.class);
            var installed = designs.detail(new BillDesignForm(FLAT, null, null));
            var expanded = codec.read(original.replace("\"maxLength\":20", "\"maxLength\":60"));
            var saved = designs.save(new BillDesignForm(FLAT, installed.version(), expanded));
            var published = designs.publish(new BillDesignForm(FLAT, saved.version(), null));
            assertThat(published.publishedVersion()).isEqualTo(2);
            assertThatThrownBy(() -> runtime.enable(state(FLAT, id, 1))).isInstanceOf(BizException.class).hasMessageContaining("版本");
            var row = runtime.detail(new BillCommandForm(FLAT, 2, id, null));
            assertThat(row.enabled()).isFalse();
            assertThat(row.values()).containsEntry("memo", "旧");
            assertThat(row.version()).isEqualTo(1);
            assertThat(row.number()).isEqualTo("M");
        });
    }

    @Test
    void upgradingCannotRestrictStoredReadOnlyReferencesToLeaves() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(TREE_MODEL, false);
            long root = save(TREE, "A", null);
            long leaf = save(TREE, "B", root);
            String original = TEMPLATE.formatted("mditem", "GROUPED", "ORGANIZATION", ",\"groupFieldId\":\"category\"", """
                    ,{"id":"category","key":"category","column":"category_id","name":"分类","type":"REFERENCE","required":true,
                      "target":"BILL","objectRef":{"objectKey":"sys.base.mdcategory","version":1,"properties":[]}},
                     {"id":"initial","key":"initial","column":"initial_id","name":"初始分类","type":"REFERENCE","target":"BILL",
                      "objectRef":{"objectKey":"sys.base.mdcategory","version":1,"properties":[],"leafOnly":false},
                      "rules":{"readOnly":true,"defaultSource":"FIELD","defaultFieldId":"category"}}
                    """, """
                    ,{"id":"categoryInput","type":"Field","fieldId":"category"},{"id":"initialInput","type":"Field","fieldId":"initial"}
                    """);
            publishDesign(original, false);
            var codec = context.getBean(BillDefinitionCodec.class);
            var store = context.getBean(BillTableStore.class);
            var unrestricted = codec.read(original);
            String restricted = original.replace("\"leafOnly\":false", "\"leafOnly\":true");
            var leaves = codec.read(restricted);
            save(GROUPED, "X", leaf);
            assertThat(store.plan(leaves, unrestricted)).isEmpty();
            save(GROUPED, "Y", root);
            assertThatThrownBy(() -> store.plan(unrestricted, leaves)).isInstanceOf(BizException.class).hasMessageContaining("初始分类");
            var editable = codec.read(restricted.replace("\"readOnly\":true", "\"readOnly\":false"));
            assertThat(store.plan(unrestricted, editable)).isEmpty();
        });
    }

    @Test
    void treeProjectsParentAndBlocksInvalidMovesAndCrossOrganizationMaintenance() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(TREE_MODEL, false);
            long root = save(TREE, "A", null);
            long child = save(TREE, "B", root);
            long leaf = save(TREE, "C", child);
            assertThat(runtime.detail(new BillCommandForm(TREE, 1, leaf, null)).parentId()).isEqualTo(child);
            assertThat(page(TREE, root, true, true)).extracting(BillRecordVO::id).containsExactlyInAnyOrder(root, child, leaf);
            assertThat(page(TREE, root, false, true)).extracting(BillRecordVO::id).containsExactlyInAnyOrder(child, leaf);
            assertThat(page(TREE, root, true, false)).extracting(BillRecordVO::id).containsExactly(root);
            assertThat(page(TREE, root, false, false)).singleElement().satisfies(row -> {
                assertThat(row.id()).isEqualTo(child);
                assertThat(row.parentId()).isEqualTo(root);
            });
            assertThatThrownBy(() -> runtime.save(command(TREE, "A", root, 0, leaf))).isInstanceOf(BizException.class).hasMessageContaining("下级");
            assertThatThrownBy(() -> runtime.disable(state(TREE, child, 0))).isInstanceOf(BizException.class).hasMessageContaining("1 条已启用的下级资料");
            runtime.disable(state(TREE, leaf, 0));
            runtime.disable(state(TREE, child, 0));
            assertThatThrownBy(() -> runtime.enable(state(TREE, leaf, 1))).isInstanceOf(BizException.class).hasMessageContaining("上级");
            assertThatThrownBy(() -> save(TREE, "D", child)).isInstanceOf(BizException.class).hasMessageContaining("上级");
            runtime.enable(state(TREE, child, 1));
            runtime.save(command(TREE, "B", child, 2, null));
            assertThat(page(TREE, root, false, true)).isEmpty();
            when(user.getOrgId()).thenReturn(2L);
            assertThat(page(TREE, null, true, true)).isEmpty();
            assertThatThrownBy(() -> save(TREE, "E", root)).isInstanceOf(BizException.class).hasMessageContaining("当前组织");
            // 唯一约束失败后本事务不可再执行其他 SQL。
            assertThatThrownBy(() -> save(TREE, " A ", null)).isInstanceOfSatisfying(BizException.class,
                    error -> assertThat(error.getCode()).isEqualTo(ResultEnum.UNIQUE_CONFLICT.getCode()));
        });
    }

    @Test
    void globalCategoryCannotBeDisabledWhileAnotherOrganizationHasAnActiveMember() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            publishDesign(TREE_MODEL, false);
            publishDesign(GROUPED_MODEL, false);
            long root = save(TREE, "A", null);
            long child = save(TREE, "B", root);
            long local = save(GROUPED, "K", child);
            assertThatThrownBy(() -> runtime.disable(state(TREE, child, 0))).isInstanceOf(BizException.class).hasMessageContaining("1 条已启用的分组资料");
            when(user.isAdministrator()).thenReturn(false);
            grant(List.of("sys:base:mdcategory:listPage", "sys:base:mdcategory:disable"));
            assertThatThrownBy(() -> runtime.disable(state(TREE, child, 0))).isInstanceOf(BizException.class)
                    .hasMessageContaining("占用").hasMessageNotContaining("1 条");
            when(user.isAdministrator()).thenReturn(true);
            runtime.disable(state(GROUPED, local, 0));
            when(user.getOrgId()).thenReturn(2L);
            long member = save(GROUPED, "M", child);
            assertThat(page(GROUPED, root, true, false)).isEmpty();
            assertThat(page(GROUPED, root, true, true)).extracting(BillRecordVO::id).containsExactly(member);
            when(user.getOrgId()).thenReturn(1L);
            assertThatThrownBy(() -> runtime.disable(state(TREE, child, 0))).isInstanceOf(BizException.class)
                    .hasMessageContaining("占用").hasMessageNotContaining("1 条");
            when(user.getOrgId()).thenReturn(2L);
            runtime.disable(state(GROUPED, member, 0));
            when(user.getOrgId()).thenReturn(1L);
            runtime.disable(state(TREE, child, 0));
            when(user.getOrgId()).thenReturn(2L);
            assertThatThrownBy(() -> runtime.enable(state(GROUPED, member, 1))).isInstanceOf(BizException.class).hasMessageContaining("分组");
            assertThatThrownBy(() -> save(GROUPED, "N", child)).isInstanceOf(BizException.class);
            when(user.getOrgId()).thenReturn(1L);
            runtime.enable(state(TREE, child, 1));
            when(user.getOrgId()).thenReturn(2L);
            runtime.enable(state(GROUPED, member, 1));
            assertThat(runtime.detail(new BillCommandForm(GROUPED, 1, member, null)).enabled()).isTrue();
        });
    }

    @Test
    void concurrentOppositeMovesWaitAndRecheckAncestorsAfterFirstCommit() throws Exception {
        var model = json.treeToValue(json.readTree(TREE_MODEL).required("definition"), BillDefinitionForm.class);
        var store = context.getBean(BillTableStore.class);
        var maintenance = context.getBean(MasterDataMaintenance.class);
        var access = new BillRuntimeReader.Access(model, 1, 1L, 1L, List.of("save"), BillFieldAccess.UNRESTRICTED);
        var ids = database.transaction.execute(status -> {
            store.install(null, model);
            long first = store.save(model, 1L, 1L, command(TREE, "A", null, null, null), false);
            long second = store.save(model, 1L, 1L, command(TREE, "B", null, null, null), false);
            return List.of(first, second);
        });
        try {
            var forward = command(TREE, "A", ids.getFirst(), 0, ids.getLast());
            var reverse = command(TREE, "B", ids.getLast(), 0, ids.getFirst());
            database.verifyContention(() -> {
                maintenance.beforeSave(access, forward);
                store.save(model, 1L, 1L, forward, false);
            }, () -> assertThatThrownBy(() -> maintenance.beforeSave(access, reverse)).isInstanceOf(BizException.class).hasMessageContaining("下级"));
        } finally {
            jdbc.execute("DROP TABLE public.t_sys_mdcategory");
        }
    }

    private List<BillRecordVO> page(String key, Long node, boolean includeNode, boolean includeChildren) {
        var request = new BillListForm();
        request.setObjectKey(key);
        request.setPublishedVersion(1);
        request.setTreeNodeId(node);
        request.setIncludeNode(includeNode);
        request.setIncludeChildren(includeChildren);
        return runtime.listPage(request).getRecords();
    }

    private MasterDataStateForm state(String key, long id, int version) {
        return new MasterDataStateForm(key, 1, user.getOrgId(), id, version);
    }

    private long save(String key, String number, Long parent) {
        return Long.parseLong(runtime.save(command(key, number, null, null, parent)));
    }

    private BillSaveForm command(String key, String number, Long id, Integer version, Long parent) {
        Map<String, Object> values = GROUPED.equals(key) ? Map.of("name", "资料" + number, "category", parent.toString()) : Map.of("name", "资料" + number);
        return new BillSaveForm(key, 1, user.getOrgId(), id, version, null, values, Map.of(), null, number, TREE.equals(key) ? parent : null);
    }
}
