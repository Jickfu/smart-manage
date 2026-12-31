package sm.domain.sys.development.billdesign.service;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.jdbc.core.JdbcTemplate;

import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 本人语义只能由受控单头字段表达。业务角色字段仍按原规则维护，不隐式参与授权。 */
final class BillDataPolicies {
    private static final Set<String> ACTIONS = Set.of("read", "save", "submit", "delete");

    private BillDataPolicies() {
    }

    static void validate(BillDefinitionForm model) {
        var policy = model.dataPolicy();
        if (policy == null) {
            return;
        }
        check(!model.hasMasterData(), "基础资料应使用资料共享范围");
        var actions = policy.actions();
        check(actions != null && !actions.isEmpty() && new HashSet<>(actions).size() == actions.size()
                && actions.stream().allMatch(action -> action != null && ACTIONS.contains(action) && ("read".equals(action) || model.operations().contains(action))),
                "请选择不重复且已启用的数据范围操作");
        var owner = owner(model);
        if (owner != null) {
            check("USER".equals(owner.type()), "本人字段必须是单头单选用户");
            var rules = owner.rules();
            check(rules == null || rules.defaultValue() == null && ("USER".equals(rules.defaultSource()) || rules.defaultSource() == null
                    && !Boolean.TRUE.equals(rules.readOnly()) && !Boolean.TRUE.equals(rules.hidden()) && rules.visibleWhen() == null && rules.readOnlyWhen() == null),
                    "本人字段由系统带入当前用户，配置隐藏或只读时请将默认值设为当前用户");
        }
    }

    static Field owner(BillDefinitionForm model) {
        var policy = model.dataPolicy();
        return policy == null || policy.selfField() == null || policy.selfField().isEmpty()
                ? null
                : BillFieldChecks.find(model.entities().getFirst(), policy.selfField());
    }

    static void initializeOwner(BillDefinitionForm model, long userId, Map<String, Object> values, BillRecordVO previous) {
        var field = owner(model);
        if (field != null && previous == null) {
            values.putIfAbsent(field.key(), Long.toString(userId));
        }
    }

    static void requireOwner(BillDefinitionForm model, long userId, Map<String, Object> values, BillRecordVO previous) {
        var field = owner(model);
        if (field != null) {
            var expected = previous == null ? Long.toString(userId) : previous.values().get(field.key());
            check(expected != null && expected.equals(values.get(field.key())), "本人字段由系统维护，不能指定或修改");
        }
    }

    /** 不能直接把历史上可任意填写的字段升级为授权凭据。发布持有设计行的排他锁并重复核验。 */
    static void checkExisting(JdbcTemplate jdbc, BillDefinitionForm installed, BillDefinitionForm next) {
        var field = owner(next);
        if (installed == null || field == null || Objects.equals(field, owner(installed))) {
            return;
        }
        var head = installed.entities().getFirst();
        var existing = head.fields().stream().filter(item -> item.id().equals(field.id())).findFirst();
        String condition = existing.map(item -> " WHERE " + BillTableFields.column(item) + " IS DISTINCT FROM create_user").orElse("");
        check(Boolean.FALSE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT FROM " + BillTableFields.table(installed, head) + condition + ")", Boolean.class)),
                "历史单据本人字段与创建人不一致，请先使用创建人判定或核实历史数据");
    }
}
