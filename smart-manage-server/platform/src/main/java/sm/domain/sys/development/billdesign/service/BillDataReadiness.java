package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.contract.BillObjectRef;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm.Field;
import sm.domain.sys.development.billdesign.model.form.BillFieldRules.Filter;
import sm.domain.sys.development.billdesign.service.BillReadinessService.Finding;
import sm.domain.sys.development.billdesign.service.BillReadinessService.ObjectInfo;
import sm.domain.sys.development.billdesign.service.BillReadinessService.Reference;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 以正式结构检查资料和字段授权。只返回是否有可用记录，不为检查者切换身份或读取业务内容。 */
@Component
@RequiredArgsConstructor
class BillDataReadiness {
    private final BillFieldAccessService fields;
    private final BillObjectReferences objects;
    private final JdbcTemplate database;
    private final CurrentUserContext current;

    boolean populated(BillDefinitionForm model, int version, long orgId) {
        var target = new BillReferenceTarget(model, orgId, current.getUserId(), BillFieldAccess.UNRESTRICTED);
        return objects.hasCandidate(target, new BillObjectRef(model.objectKey(), version, null, List.of()), null);
    }

    List<Finding> checkInputs(ObjectInfo info, long orgId, Long userId, boolean submit, boolean creating) {
        var keys = info.references().stream().filter(ref -> !ref.code()).map(Reference::key).collect(Collectors.toSet());
        keys.add(info.key());
        var targets = fields.targets(keys, orgId, userId == null ? current.getUserId() : userId, userId == null);
        check(targets.keySet().containsAll(keys), "缺少正式业务对象，请重新检查");
        var source = targets.get(info.key());
        var model = source.model();
        var results = new LinkedHashMap<String, Finding>();
        var references = info.references().stream().collect(Collectors.toMap(Reference::key, Function.identity()));
        var available = new HashMap<Candidates, Boolean>();
        var denied = new ArrayList<String>();
        var readOnly = new ArrayList<String>();
        var head = model.entities().getFirst();
        var owner = BillDataPolicies.owner(model);
        boolean plain = creating && !info.hasServerPlugins() && (model.rules() == null || model.rules().isEmpty());
        for (var section : model.entities()) {
            for (var field : section.fields()) {
                // 分录可不填。已有单据、插件赋值、默认值和条件规则需要结合具体数据判断。
                boolean mandatory = plain && section == head && field != owner && requiresInput(field, submit || model.hasMasterData());
                if (!source.fields().writable(field.id())) {
                    (mandatory ? denied : readOnly).add(field.name());
                }
                var filter = field.rules() == null ? null : field.rules().filter();
                var selection = field.rules() == null ? null : field.rules().selection();
                var predicate = selection == null ? null : new BillSelectionPlan(model, section, field).fixedBase();
                var fixed = filter != null && filter.fieldId() == null ? filter : null;
                if ("BASIC".equals(BillReferenceSource.target(field))) {
                    var key = new Candidates(BillReferenceSource.of(field), fixed, predicate);
                    if (!available.computeIfAbsent(key, item -> hasBasic(item, orgId))) {
                        missing(results, field.category(), field.name() + "对应的通用基础资料没有符合条件的启用末级记录", mandatory, false);
                    }
                    continue;
                }
                var ref = field.objectRef();
                if (ref == null) {
                    continue;
                }
                var metadata = references.get(ref.objectKey());
                check(metadata != null, "引用登记已变化，请重新检查");
                if (metadata.code()) {
                    continue;
                }
                var target = targets.get(ref.objectKey());
                if (!target.displayReadable(ref) || !BillSelectionPlan.readable(selection, target) || filter != null && !target.propertyReadable(filter.attribute())) {
                    results.put("field:" + field.id(), new Finding(mandatory, "字段授权",
                            field.name() + "不可读取" + metadata.name() + "的引用名称或过滤属性", "RESOURCES"));
                    continue;
                }
                // 单据的实际归属、代码提供方及同行条件必须结合实际录入核对，仅对正式资料执行存在性检查。
                if (metadata.master() && !available.computeIfAbsent(new Candidates(BillReferenceSource.of(field), fixed, predicate),
                        key -> objects.hasCandidate(target, ref, fixed, predicate))) {
                    missing(results, ref.objectKey(), metadata.name() + "在该组织没有符合条件的启用资料", mandatory,
                            ref.objectKey().startsWith(info.key().substring(0, info.key().lastIndexOf('.') + 1)));
                }
            }
        }
        if (!denied.isEmpty()) {
            results.put("!denied", new Finding(true, "字段授权", "必填字段不可写 " + String.join("、", denied), "RESOURCES"));
        }
        if (!readOnly.isEmpty()) {
            results.put("!readonly", new Finding(false, "字段授权", "受限字段 " + String.join("、", readOnly) + "，需核对实际输入和赋值规则", "RESOURCES"));
        }
        return List.copyOf(results.values());
    }

    private static boolean requiresInput(Field field, boolean submit) {
        var rules = field.rules();
        return BillFieldChecks.needsValue(field, submit)
                && (rules == null || rules.defaultValue() == null && rules.defaultSource() == null && rules.sumFieldId() == null);
    }

    private record Candidates(BillReferenceSource source, Filter fixed, SelectionPredicate predicate) {
    }

    private boolean hasBasic(Candidates key, long orgId) {
        var params = new HashMap<>(key.source().params(orgId));
        String sql = key.source().query(true) + " WHERE true";
        if (key.fixed() != null) {
            params.put("expected", key.fixed().value());
            sql += BillReferenceSource.filter(key.fixed(), ":expected");
        }
        sql += BillReferenceOptions.condition(key.predicate(), params);
        return Boolean.TRUE.equals(new NamedParameterJdbcTemplate(database).queryForObject("SELECT EXISTS (SELECT 1" + sql + ")", params, Boolean.class));
    }

    private static void missing(Map<String, Finding> results, String key, String reason, boolean mandatory, boolean local) {
        var finding = new Finding(mandatory, "资料准备", reason + "（" + key + "）", local ? "INITIALIZE" : "RESOURCES");
        results.merge(key, finding, (previous, next) -> previous.blocked() ? previous : next);
    }
}
