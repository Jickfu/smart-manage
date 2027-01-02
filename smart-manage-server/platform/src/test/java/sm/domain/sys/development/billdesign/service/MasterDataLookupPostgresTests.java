package sm.domain.sys.development.billdesign.service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery;
import sm.domain.sys.development.billdesign.contract.BillReferenceQuery.Purpose;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Section;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.development.billdesign.model.form.BillListView;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.form.BillTreeForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillTreeVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static sm.domain.sys.development.billdesign.service.MasterDataChecksTests.model;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class MasterDataLookupPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture();
    private final BillTableStore store = new BillTableStore(database.jdbc, null, null, null);
    private final BillRuntimeReader reader = mock(BillRuntimeReader.class);
    private final BillObjectReferences objects = new BillObjectReferences(new CodeBillCatalog(List.of()), null, reader, database.jdbc, null);
    private final BillReferenceQuery all = new BillReferenceQuery(1, 20, "", null, null, null, null);

    private long create(BillDefinitionForm model, long org, String code, Long parent) {
        var values = Map.<String, Object>of("name", "城市" + code, "rate", "530.00", "note", "内部备注");
        return store.save(model, org, 55, new BillSaveForm(model.objectKey(), 1, org, null, null, null, values, Map.of(), null, code, parent), false);
    }

    private BillRuntimeReader.Access grant(BillDefinitionForm model) {
        var access = new BillRuntimeReader.Access(model, 1, 66, 2, List.of("reference"), BillFieldAccess.UNRESTRICTED);
        when(reader.access(model.objectKey(), null, "reference")).thenReturn(access);
        return access;
    }

    @Test
    void readinessAndLookupUseTheSameFieldAccessScopeAndFixedConditions() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("TREE", "ORGANIZATION", List.of("rate"));
            store.install(null, city);
            long parent = create(city, 2, "A", null);
            create(city, 2, "B", parent);
            create(city, 1, "C", null);
            var ref = new BillObjectRef(city.objectKey(), 1, null, List.of(), true);
            var target = new BillReferenceTarget(grant(city));
            assertThat(objects.hasCandidate(target, ref, new Filter("number", "EQ", "A", null))).isFalse();
            assertThat(objects.hasCandidate(target, ref, new Filter("number", "EQ", "C", null))).isFalse();
            assertThat(objects.hasCandidate(target, ref, new Filter("number", "EQ", "B", null))).isTrue();
            var limited = new BillReferenceTarget(grant(excluding(city, "B")));
            assertThat(objects.hasCandidate(limited, ref, null)).isFalse();
            var denied = new BillRuntimeReader.Access(city, 1, 66, 2, List.of("reference"), new BillFieldAccess(Set.of("title"), Set.of()));
            when(reader.access(city.objectKey(), null, "reference")).thenReturn(denied);
            assertThat(new BillReferenceTarget(denied).displayReadable(ref)).isFalse();
            assertThatThrownBy(() -> objects.page(ref, all)).isInstanceOf(BizException.class).hasMessageContaining("引用显示名称");
        });
    }

    @Test
    void visibleLeavesAndPublicColumnsAreIndependentOfOwnerAndMaintenance() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("TREE", "GLOBAL", List.of("rate"));
            store.install(null, city);
            var access = grant(city);
            var parent = create(city, 1, "A", null);
            var child = create(city, 1, "B", parent);
            create(city, 2, "C", null);
            var view = new MasterDataLookup(database.jdbc, reader, null).view(access, false);
            assertThat(view.nodes()).hasSize(3);
            assertThat(view.columns()).hasSize(1);
            var ref = new BillObjectRef(city.objectKey(), 1, null, List.of(), true);
            var form = new BillReferenceForm();
            form.setTreeNodeId(parent);
            var page = objects.page(ref, all, null, form, Purpose.SELECT);
            assertThat(page.total()).isOne();
            assertThat(page.records().getFirst().id()).isEqualTo(child);
            assertThat(page.records().getFirst().properties()).containsExactlyEntriesOf(Map.of("field:rate", "530.00"));
            form.setIncludeChildren(false);
            assertThat(objects.page(ref, all, null, form, Purpose.SELECT).records()).isEmpty();
            form.setIncludeChildren(true);
            form.setIncludeNode(false);
            var every = new BillObjectRef(city.objectKey(), 1, null, List.of());
            assertThat(objects.page(every, all, null, form, Purpose.SELECT).records()).hasSize(1);
            assertThat(objects.page(every, all).records()).allSatisfy(item -> assertThat(item.properties()).isEmpty());
            var parentQuery = new BillReferenceQuery(1, 1, null, List.of(parent), null, null, null);
            assertThat(objects.page(ref, parentQuery, null, null, Purpose.VALIDATE).records()).isEmpty();
        });
    }

    @Test
    void listTreeOnlyContainsVisibleUsedRecordsWithAccessibleAncestorsAndEditorAppliesItsOwnFilter() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("TREE", "GLOBAL", List.of("rate"));
            store.install(null, city);
            grant(city);
            long root = create(city, 1, "A", null);
            long visible = create(city, 1, "B", root);
            long other = create(city, 1, "C", root);
            create(city, 2, "D", null);
            var bill = source(city.objectKey());
            write(bill, 66, visible, "B");
            write(bill, 77, other, "C");
            var list = new BillTreeForm(bill.model().objectKey(), 1, "selected", true);
            assertThat(objects.tree(bill, list).nodes()).extracting(BillTreeVO.Node::id).containsExactly(root, visible);
            assertThatThrownBy(() -> objects.tree(bill, new BillTreeForm(bill.model().objectKey(), 1, "fixed", true)))
                    .isInstanceOf(BizException.class).hasMessageContaining("未开放列表筛选");
            assertThatThrownBy(() -> objects.tree(bill, new BillTreeForm(bill.model().objectKey(), 1, "selected", false)))
                    .isInstanceOf(BizException.class).hasMessageContaining("引用过滤");
            var linked = new BillTreeForm(bill.model().objectKey(), 1, "selected", false, "D");
            assertThat(objects.tree(bill, linked).nodes()).extracting(BillTreeVO.Node::number).containsExactly("D");
            var fixed = new BillTreeForm(bill.model().objectKey(), 1, "fixed", false);
            assertThat(objects.tree(bill, fixed).nodes()).extracting(BillTreeVO.Node::id).containsExactly(root, other);
            // 目标资料收窄了自身固定条件后，原先的父节点及父节点标识都不应再下发。
            grant(excluding(city, "A"));
            assertThat(objects.tree(bill, list).nodes()).singleElement().satisfies(node -> {
                assertThat(node.id()).isEqualTo(visible);
                assertThat(node.parentId()).isNull();
            });
        });
    }

    private BillDefinitionForm excluding(BillDefinitionForm city, String number) {
        var view = new BillListView(List.of(), List.of(), "CONTAINS", List.of(), List.of(),
                List.of(new BillListView.Filter("sys:number", "NE", List.of(number))), List.of(), null, null, null, false);
        return new BillDefinitionForm(city.objectKey(), city.name(), city.entities(), null, city.listFields(),
                city.operations(), List.of(), view, false, city.masterData());
    }

    @Test
    void maintenanceAndReferenceFiltersStopAtHiddenTreeNodes() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = excluding(model("TREE", "GLOBAL", List.of()), "B");
            store.install(null, city);
            var access = grant(city);
            long root = create(city, 2, "A", null);
            long hidden = create(city, 2, "B", root);
            create(city, 2, "C", hidden);
            var nodes = new MasterDataLookup(database.jdbc, reader, null).view(access, false).nodes();
            assertThat(nodes).extracting(BillTreeVO.Node::number).containsExactly("A", "C");
            assertThat(nodes).allSatisfy(node -> assertThat(node.parentId()).isNull());
            var ref = new BillObjectRef(city.objectKey(), 1, null, List.of());
            var form = new BillReferenceForm();
            form.setTreeNodeId(root);
            assertThat(objects.page(ref, all, null, form, Purpose.SELECT).records()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(root));
            assertThat(store.listPage(city, 2, 66, form).getRecords()).extracting(BillRecordVO::id).containsExactly(root);
            form.setTreeNodeId(hidden);
            form.setIncludeNode(false);
            for (boolean recursive : List.of(false, true)) {
                form.setIncludeChildren(recursive);
                assertThat(objects.page(ref, all, null, form, Purpose.SELECT).records()).isEmpty();
                assertThat(store.listPage(city, 2, 66, form).getRecords()).isEmpty();
            }
        });
    }

    @Test
    void groupedSelectionStartsAtAuthorizedMembersAndOnlyIncludesTheirCategoryPaths() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("TREE", "GLOBAL", List.of());
            var project = JsonMapper.builder().build().readValue("""
                    {"objectKey":"sys.base.project","name":"项目","masterData":{"structure":"GROUPED","scope":"ORGANIZATION","groupFieldId":"city","lookupFields":[]},
                     "entities":[{"id":"head","key":"head","name":"项目","tableName":"t_sys_verify_project","fields":[
                        {"id":"title","key":"name","column":"name","name":"名称","type":"TEXT","required":true},
                        {"id":"city","key":"city","column":"city_id","name":"城市","type":"REFERENCE","required":true,
                         "target":"BILL","objectRef":{"objectKey":"sys.base.city","version":1,"properties":[]}}]}],
                     "listFields":["title"],"operations":["save","enable","disable"],"plugins":[]}
                    """, BillDefinitionForm.class);
            store.install(null, city);
            store.install(null, project);
            grant(city);
            grant(project);
            long root = create(city, 1, "A", null);
            long east = create(city, 1, "B", root);
            long south = create(city, 1, "C", root);
            var source = source(project.objectKey());
            long first = createProject(project, "B", east);
            createProject(project, "C", south);
            write(source, 66, first, "B");
            var list = new BillTreeForm(source.model().objectKey(), 1, "selected", true);
            assertThat(objects.tree(source, list).nodes()).extracting(BillTreeVO.Node::id).containsExactly(root, east);
            var fixed = new BillTreeForm(source.model().objectKey(), 1, "fixed", false);
            assertThat(objects.tree(source, fixed).nodes()).extracting(BillTreeVO.Node::id).containsExactly(root, south);

            var projectRef = new BillObjectRef(project.objectKey(), 1, null, List.of());
            var restricted = new BillReferenceForm();
            var narrowed = excluding(city, "B");
            grant(narrowed);
            restricted.setTreeNodeId(root);
            assertThat(objects.page(projectRef, all, null, restricted, Purpose.SELECT).total()).isOne();
            assertThat(store.listPage(project, 2, 66, restricted, narrowed).getTotal()).isOne();
            restricted.setTreeNodeId(east);
            restricted.setIncludeChildren(false);
            assertThat(objects.page(projectRef, all, null, restricted, Purpose.SELECT).records()).isEmpty();
            assertThat(store.listPage(project, 2, 66, restricted, narrowed).getRecords()).isEmpty();

            when(reader.access(city.objectKey(), null, "reference")).thenThrow(new BizException(ResultEnum.PERMISSION_ERROR, "分类权限已收回"));
            var flat = objects.tree(source, fixed);
            assertThat(flat.structure()).isEqualTo("FLAT");
            assertThat(flat.nodes()).isEmpty();
            assertThat(objects.page(projectRef, all).total()).isEqualTo(2);
            assertThatThrownBy(() -> objects.page(projectRef, all, null, restricted, Purpose.SELECT))
                    .isInstanceOf(BizException.class).hasMessageContaining("分类权限");
            var maintenance = new MasterDataLookup(database.jdbc, reader, null).view(reader.access(project.objectKey(), null, "reference"), true);
            assertThat(maintenance.structure()).isEqualTo("FLAT");
        });
    }

    private BillRuntimeReader.Access source(String target) {
        var model = JsonMapper.builder().build().readValue("""
                {"objectKey":"sys.base.trip","name":"出差","entities":[{"id":"head","key":"head","name":"单头","tableName":"t_sys_verify_trip","fields":[
                   {"id":"code","key":"code","column":"code","name":"指定编码","type":"TEXT"},
                   {"id":"selected","key":"selected","column":"selected_id","name":"联动资料","type":"REFERENCE","target":"BILL",
                    "objectRef":{"objectKey":"%1$s","version":1,"properties":[]},"rules":{"filter":{"attribute":"number","operator":"EQ","fieldId":"code"}}},
                   {"id":"fixed","key":"fixed","column":"fixed_id","name":"限定资料","type":"REFERENCE","target":"BILL",
                    "objectRef":{"objectKey":"%1$s","version":1,"properties":[]},"rules":{"filter":{"attribute":"number","operator":"EQ","value":"C"}}}]}],
                 "listView":{"columns":[{"id":"codeCol","path":"code"}],"common":["selected"],"quick":[],"advanced":[],"fixedFilters":[],"defaultFilters":[]},
                 "listFields":["code"],"operations":["save"],"plugins":[]}
                """.formatted(target), BillDefinitionForm.class);
        store.install(null, model);
        return new BillRuntimeReader.Access(model, 1, 66, 2, List.of("listPage", "detail", "save"), BillFieldAccess.UNRESTRICTED);
    }

    private void write(BillRuntimeReader.Access access, long user, long id, String number) {
        var values = new HashMap<String, Object>();
        values.put("code", number);
        values.put("selected", Long.toString(id));
        values.put("fixed", null);
        var form = new BillSaveForm(access.model().objectKey(), 1, 2L, null, null, LocalDate.of(2030, 1, 1), values, Map.of());
        store.save(access.model(), 2L, user, form, false);
    }

    private long createProject(BillDefinitionForm model, String number, long city) {
        var values = Map.<String, Object>of("name", "项目" + number, "city", Long.toString(city));
        return store.save(model, 2, 66, new BillSaveForm(model.objectKey(), 1, 2L, null, null, null, values, Map.of(), null, number, null), false);
    }

    @Test
    void savedListFilterLabelsKeepDisabledItemsOnlyForVisibleUsedReferences() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("FLAT", "ORGANIZATION", List.of("rate"));
            store.install(null, city);
            long selected = create(city, 2, "A", null);
            long excluded = create(city, 2, "B", null);
            long hidden = create(city, 2, "C", null);
            long unused = create(city, 2, "D", null);
            grant(excluding(city, "B"));
            var bill = source(city.objectKey());
            write(bill, 66, selected, "A");
            write(bill, 66, excluded, "B");
            write(bill, 77, hidden, "C");
            database.jdbc.update("UPDATE public.t_sys_verify_city SET enabled = FALSE WHERE id = ?", selected);
            var references = new BillReferences(database.jdbc, objects);
            var form = new BillReferenceForm();
            form.setFieldId("selected");
            form.setScope("LIST");
            assertThat(references.options(bill.model(), form, 2, 66).getRecords()).isEmpty();
            form.setIds(List.of(selected, excluded, hidden, unused));
            assertThat(references.options(bill.model(), form, 2, 66).getRecords()).singleElement().satisfies(item -> {
                assertThat(item.id()).isEqualTo(selected);
                assertThat(item.name()).isEqualTo("城市A");
                assertThat(item.disabled()).isTrue();
                assertThat(item.properties()).isEmpty();
            });
            form.setScope(null);
            form.setFilterValue("A");
            assertThat(references.options(bill.model(), form, 2, 66).getRecords()).isEmpty();
            form.setScope("LIST");
            when(reader.access(city.objectKey(), null, "reference")).thenThrow(new BizException(ResultEnum.PERMISSION_ERROR, "资料授权已撤销"));
            assertThatThrownBy(() -> references.options(bill.model(), form, 2, 66)).isInstanceOf(BizException.class).hasMessageContaining("资料授权已撤销");
        });
    }

    @Test
    void retainedDisabledValueStillNeedsScopeAndPermissionAndCannotBeUsedAsNew() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var city = model("FLAT", "ORGANIZATION", List.of("rate"));
            store.install(null, city);
            grant(city);
            var foreign = create(city, 1, "A", null);
            var local = create(city, 2, "A", null);
            var ref = new BillObjectRef(city.objectKey(), 1, null, List.of());
            assertThat(objects.page(ref, all).records()).singleElement().satisfies(item -> assertThat(item.id()).isEqualTo(local));
            var field = new Field("city", "city", "城市", "REFERENCE", "city_id", true, null, null, null, null, null, "BILL", null, ref);
            var bill = new BillDefinitionForm("sys.base.trip", "出差", List.of(new Section("head", "head", "出差", "t_sys_verify_trip", List.of(field))),
                    null, List.of("city"), List.of("save"), List.of(), null, false);
            var references = new BillReferences(database.jdbc, objects);
            var values = Map.<String, Object>of("city", Long.toString(local));
            var input = new BillSaveForm(bill.objectKey(), 1, 2L, 100L, 1, null, values, Map.of());
            var previous = new BillRecordVO(100L, 1, "100", null, null, values, Map.of());
            references.validate(bill, input, 2, null);
            database.jdbc.update("UPDATE public.t_sys_verify_city SET enabled = FALSE WHERE id = ?", local);
            assertThat(objects.page(ref, all).records()).isEmpty();
            assertThat(objects.page(ref, all, null, null, Purpose.HISTORY).records()).singleElement().satisfies(item -> {
                assertThat(item.id()).isNotEqualTo(foreign);
                assertThat(item.disabled()).isTrue();
                assertThat(item.name()).isEqualTo("城市A");
            });
            var labels = references.decorate(bill, List.of(previous), 2).getFirst().labels();
            assertThat(labels).containsEntry("city", "城市A（已停用）").containsEntry("city.name", "城市A").containsEntry("city.disabled", "true");
            for (boolean lock : List.of(false, true)) {
                var data = references.business(bill, previous, 2, lock).data("head", values);
                assertThat(data.references().get("city").getFirst().available()).isFalse();
            }
            references.validate(bill, input, 2, previous);
            assertThatThrownBy(() -> references.validate(bill, input, 2, null)).isInstanceOf(BizException.class);
            when(reader.access(city.objectKey(), null, "reference")).thenThrow(new BizException(ResultEnum.PERMISSION_ERROR, "资料授权已撤销"));
            assertThatThrownBy(() -> references.validate(bill, input, 2, previous)).isInstanceOf(BizException.class);
        });
    }
}
