package sm.domain.sys.base.numberrule.service;

import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.numberrule.contract.NumberPublication;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.NumberResetPeriod;
import sm.domain.sys.base.numberrule.model.entity.NumberReferenceEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 发布原子登记引用和受管规则。计数器只归正式取号事务维护，导入、升级和停用均保留。 */
@Component
@RequiredArgsConstructor
class NumberPublicationGateway implements NumberPublication {
    private final NumberReferenceMapper references;
    private final NumberRuleMapper rules;
    private final NumberRuleSegmentMapper segments;
    private final NumberReferenceRegistry registry;

    private record Plan(NumberReferenceEntity reference, NumberRuleEntity rule, List<NumberRuleSegmentEntity> segments) {
    }

    @Override
    public boolean preflight(Target installed, Target next) {
        var prepared = plan(installed, next);
        return !"LOCAL".equals(next.source()) || validBinding(next, prepared.reference());
    }

    private Plan plan(Target installed, Target next) {
        String key = next.referenceKey();
        check(!registry.registeredByCode(key), "编号引用已由代码注册：" + key);
        var reference = findReference(key);
        if (reference == null) {
            check(installed == null || installed.source() == null, "已发布对象的编号引用缺失：" + key);
        } else {
            var owner = references.selectDesign(key);
            check(installed != null && owner != null && next.featureKey().equals(owner.featureKey())
                    && next.kind().name().equals(owner.designKind()) && Objects.equals(installed.source(), reference.getRuleSource()),
                    "编号引用已被其他功能占用或登记有变化：" + key);
        }
        if (!next.managed()) {
            return new Plan(reference, null, List.of());
        }
        var values = next.segments().stream().map(NumberSegmentRenderer::toSegment).toList();
        validate(next, next.scopeType(), next.resetPeriod(), next.startValue(), values);
        var rule = findRule(managedKey(next));
        if (rule != null) {
            check(reference != null && key.equals(rule.getReferenceKey()) && Boolean.TRUE.equals(rule.getManaged()), "受管编号规则键已被占用：" + rule.getRuleKey());
            if (!rule.getScopeType().equals(next.scopeType()) || !rule.getResetPeriod().equals(next.resetPeriod())) {
                check(rules.countCounters(rule.getRuleKey()) == 0, "受管编号已产生流水，不能更换分段策略，请改用独立的本地编号规则：" + key);
            }
        }
        if (installed != null && installed.managed()) {
            check(rule != null && rule.getRuleKey().equals(reference.getDefaultRuleKey()), "已发布对象的受管规则缺失或默认绑定已变化：" + key);
        }
        return new Plan(reference, rule, values);
    }

    @Override
    public void publish(Target installed, Target next, long featureId, long actor) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "编号登记必须在发布事务中执行");
        }
        var plan = plan(installed, next);
        var reference = plan.reference();
        if (reference == null) {
            reference = new NumberReferenceEntity();
            reference.setReferenceKey(next.referenceKey());
            reference.setFeatureId(featureId);
            reference.setDesignKind(next.kind().name());
            reference.setCreateUser(actor);
            reference.setVersion(0);
            reference.setName(next.name());
            check(references.insert(reference) == 1, "编号引用登记失败");
        } else {
            check(Objects.equals(featureId, reference.getFeatureId()), "编号引用的功能归属已变化");
        }
        if (next.managed()) {
            if (!next.equals(installed)) {
                writeManaged(next, plan, actor);
            }
            reference.setDefaultRuleKey(managedKey(next));
        } else if (installed != null && installed.managed()) {
            // 受管转本地时必须由目标环境显式选择规则，不能把原方案规则当成本地绑定。
            reference.setDefaultRuleKey(null);
        }
        reference.setName(next.name());
        reference.setRuleSource(next.source());
        reference.setUpdateUser(actor);
        check(references.updateById(reference) == 1, "编号引用已变化，请重新检查并发布");
    }

    private void writeManaged(Target target, Plan plan, long actor) {
        var rule = plan.rule();
        if (rule == null) {
            rule = new NumberRuleEntity();
            rule.setRuleKey(managedKey(target));
            rule.setReferenceKey(target.referenceKey());
            rule.setManaged(true);
            rule.setCreateUser(actor);
        }
        rule.setName(target.name());
        rule.setScopeType(target.scopeType());
        rule.setResetPeriod(target.resetPeriod());
        rule.setStartValue(target.startValue().longValue());
        rule.setEnabled(true);
        rule.setUpdateUser(actor);
        NumberRuleWriter.write(rules, segments, rule, plan.segments());
    }

    @Override
    public boolean ready(Target target) {
        var reference = findReference(target.referenceKey());
        return reference != null && Objects.equals(target.source(), reference.getRuleSource()) && validBinding(target, reference);
    }

    private boolean validBinding(Target target, NumberReferenceEntity reference) {
        if (reference == null || reference.getDefaultRuleKey() == null) {
            return false;
        }
        var rule = findRule(reference.getDefaultRuleKey());
        if (rule == null || !rule.getEnabled() || !target.referenceKey().equals(rule.getReferenceKey())
                || target.managed() != Boolean.TRUE.equals(rule.getManaged())) {
            return false;
        }
        var values = segments.selectList(new LambdaQueryWrapper<NumberRuleSegmentEntity>()
                .eq(NumberRuleSegmentEntity::getRuleKey, rule.getRuleKey()).orderByAsc(NumberRuleSegmentEntity::getSort));
        try {
            var actual = registry.require(target.referenceKey());
            if (!actual.equals(NumberReferenceRegistry.design(target.referenceKey(), target.featureKey(), target.kind()))) {
                return false;
            }
            validate(target, rule.getScopeType(), rule.getResetPeriod(), rule.getStartValue(), values);
            return true;
        } catch (BizException invalid) {
            return false;
        }
    }

    private void validate(Target target, String scope, String period, long start, List<NumberRuleSegmentEntity> values) {
        var definition = NumberReferenceRegistry.design(target.referenceKey(), target.featureKey(), target.kind());
        NumberSegmentRenderer.requireScope(scope, definition);
        NumberResetPeriod reset;
        try {
            reset = NumberResetPeriod.valueOf(period);
        } catch (NullPointerException | IllegalArgumentException invalid) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号重置周期无效");
        }
        NumberSegmentRenderer.validateForMaintenance(values, definition, reset, start, rules::maxOrganizationNumberLength);
    }

    private NumberReferenceEntity findReference(String key) {
        return references.selectOne(new LambdaQueryWrapper<NumberReferenceEntity>().eq(NumberReferenceEntity::getReferenceKey, key));
    }

    private NumberRuleEntity findRule(String key) {
        return rules.selectOne(new LambdaQueryWrapper<NumberRuleEntity>().eq(NumberRuleEntity::getRuleKey, key));
    }

    private static String managedKey(Target target) {
        return target.referenceKey() + ".managed";
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new BizException(ResultEnum.DATA_CONFLICT, message);
        }
    }
}
