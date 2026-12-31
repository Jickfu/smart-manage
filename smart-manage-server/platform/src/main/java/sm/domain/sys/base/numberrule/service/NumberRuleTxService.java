package sm.domain.sys.base.numberrule.service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.NumberResetPeriod;
import sm.domain.sys.base.numberrule.model.entity.NumberReferenceEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDefaultForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSaveForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleStatusForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class NumberRuleTxService {
    private final NumberRuleMapper mapper;
    private final NumberReferenceMapper referenceMapper;
    private final NumberRuleSegmentMapper segmentMapper;
    private final NumberReferenceRegistry referenceRegistry;

    public Long save(NumberRuleSaveForm form) {
        normalize(form);
        NumberReferenceEntity reference = requireReference(form.getReferenceKey());
        NumberReferenceDefinition definition = referenceRegistry.require(reference.getReferenceKey());
        List<NumberRuleSegmentEntity> segments = NumberSegmentRenderer.toSegments(form.getSegments());
        OptionalInt categoryLimit = validateConfiguration(form.getScopeType(), form.getResetPeriod(), form.getStartValue(), segments, definition);

        NumberRuleEntity entity;
        if (form.getId() == null) {
            entity = new NumberRuleEntity();
            entity.setSystemPreset(false);
            entity.setEnabled(true);
        } else {
            entity = requireRule(form.getId());
            requireVersion(entity, form.getVersion());
            requireEditable(entity);
            if (!entity.getRuleKey().equals(form.getRuleKey())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "编号规则键是稳定身份，创建后不能修改");
            }
            if (!entity.getReferenceKey().equals(form.getReferenceKey())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "编号规则创建后不能更换编号引用");
            }
            if (Boolean.TRUE.equals(entity.getSystemPreset()) && !entity.getScopeType().equals(form.getScopeType())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "系统预置规则不能修改流水作用域");
            }
            if (reference.getDesignKind() != null && (!entity.getScopeType().equals(form.getScopeType()) || !entity.getResetPeriod().equals(form.getResetPeriod()))
                    && mapper.countCounters(entity.getRuleKey()) > 0) {
                throw new BizException(ResultEnum.PARAM_ERROR, "已产生流水，变更作用域或重置周期请新建规则并切换默认绑定");
            }
            if (categoryLimit.isPresent()) {
                checkCategoryNumbers(Map.of(entity.getRuleKey(), categoryLimit.getAsInt()));
            }
        }
        long duplicates = mapper.selectCount(new LambdaQueryWrapper<NumberRuleEntity>()
                .eq(NumberRuleEntity::getRuleKey, form.getRuleKey())
                .ne(form.getId() != null, NumberRuleEntity::getId, form.getId()));
        if (duplicates > 0) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号规则键已存在");
        }

        entity.setRuleKey(form.getRuleKey());
        entity.setReferenceKey(form.getReferenceKey());
        entity.setName(form.getName());
        entity.setScopeType(form.getScopeType());
        entity.setResetPeriod(form.getResetPeriod());
        entity.setStartValue(form.getStartValue().longValue());
        entity.setDescription(form.getDescription());
        NumberRuleWriter.write(mapper, segmentMapper, entity, segments);
        return entity.getId();
    }

    public void updateEnabled(List<NumberRuleStatusForm.Item> items, boolean enabled) {
        if (items == null || items.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号规则ID不能为空");
        }
        Map<Long, Integer> versions = new HashMap<>();
        for (var item : items) {
            if (versions.putIfAbsent(item.id(), item.version()) != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "不能重复选择编号规则");
            }
        }
        List<NumberRuleEntity> rules = mapper.selectForUpdate(List.copyOf(versions.keySet()));
        if (rules.size() != versions.size()) {
            throw new BizException(ResultEnum.NOT_FOUND, "部分编号规则不存在");
        }
        for (NumberRuleEntity rule : rules) {
            requireVersion(rule, versions.get(rule.getId()));
            requireEditable(rule);
        }
        if (enabled) {
            validateStoredRules(rules);
        }
        for (NumberRuleEntity rule : rules) {
            if (!enabled && (mapper.countDefaultReferences(rule.getRuleKey()) > 0
                    || mapper.countCategoryReferences(rule.getRuleKey(), true) > 0)) {
                throw new BizException(ResultEnum.PARAM_ERROR,
                        "编号规则仍被默认规则或自动编号分类引用，请先更换引用：" + rule.getName());
            }
            if (Objects.equals(rule.getEnabled(), enabled)) {
                continue;
            }
            rule.setEnabled(enabled);
            if (mapper.updateById(rule) != 1) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "编号规则已被其他用户修改");
            }
        }
    }

    public void setDefault(NumberRuleDefaultForm form) {
        NumberRuleEntity rule = requireRule(form.id());
        requireVersion(rule, form.version());
        requireEditable(rule);
        if (!Boolean.TRUE.equals(rule.getEnabled())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "停用的编号规则不能设为默认规则");
        }
        validateStoredRules(List.of(rule));
        NumberReferenceEntity reference = requireReference(rule.getReferenceKey());
        if ("MANAGED".equals(reference.getRuleSource())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "当前默认规则随方案发布，请先在对象设计中改为本地绑定");
        }
        if (!Objects.equals(reference.getVersion(), form.referenceVersion())) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "默认规则已变化，请刷新后重新确认");
        }
        if (Objects.equals(reference.getDefaultRuleKey(), rule.getRuleKey())) {
            return;
        }
        reference.setDefaultRuleKey(rule.getRuleKey());
        if (referenceMapper.updateById(reference) != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号引用已被其他用户修改");
        }
    }

    public void delete(Long id, Integer version) {
        NumberRuleEntity entity = requireRule(id);
        requireVersion(entity, version);
        requireEditable(entity);
        if (Boolean.TRUE.equals(entity.getSystemPreset())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统预置编号规则不能删除");
        }
        // 手工模式不取号，但分类仍通过外键绑定规则。停用与删除的引用口径不同。
        if (mapper.countCategoryReferences(entity.getRuleKey(), false) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号规则仍被基础资料分类引用，请先更换分类的编号规则（含人工填写模式）");
        }
        if (mapper.countDefaultReferences(entity.getRuleKey()) > 0 || mapper.countCounters(entity.getRuleKey()) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "默认规则或已产生流水的编号规则不能删除");
        }
        segmentMapper.delete(new LambdaQueryWrapper<NumberRuleSegmentEntity>()
                .eq(NumberRuleSegmentEntity::getRuleKey, entity.getRuleKey()));
        int affected = mapper.delete(new LambdaQueryWrapper<NumberRuleEntity>()
                .eq(NumberRuleEntity::getId, id)
                .eq(NumberRuleEntity::getVersion, version));
        if (affected != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号规则已被其他用户修改");
        }
    }

    /** 历史规则可能早于当前格式约束，启用和设为默认时在规则锁内按现行规则复验。 */
    private void validateStoredRules(List<NumberRuleEntity> rules) {
        var byRule = segmentMapper.selectList(new LambdaQueryWrapper<NumberRuleSegmentEntity>()
                .in(NumberRuleSegmentEntity::getRuleKey, rules.stream().map(NumberRuleEntity::getRuleKey).toList()))
                .stream().collect(Collectors.groupingBy(NumberRuleSegmentEntity::getRuleKey));
        Map<String, Integer> categoryLimits = new HashMap<>();
        for (NumberRuleEntity rule : rules) {
            var segments = byRule.getOrDefault(rule.getRuleKey(), List.of());
            validateConfiguration(rule.getScopeType(), rule.getResetPeriod(), rule.getStartValue(),
                    segments, referenceRegistry.require(rule.getReferenceKey()))
                    .ifPresent(limit -> categoryLimits.put(rule.getRuleKey(), limit));
        }
        checkCategoryNumbers(categoryLimits);
    }

    // 同一规则可能被多个分类引用，用实际编码批量复验，不能依赖预览中的示例值。
    private void checkCategoryNumbers(Map<String, Integer> limits) {
        if (limits.isEmpty()) {
            return;
        }
        for (var category : mapper.selectAutomaticCategoryNumbers(limits.keySet())) {
            NumberSegmentRenderer.validateCategoryNumber(category.number(), limits.get(category.ruleKey()));
        }
    }

    private void normalize(NumberRuleSaveForm form) {
        form.setRuleKey(form.getRuleKey().trim());
        form.setReferenceKey(form.getReferenceKey().trim());
        form.setName(form.getName().trim());
        form.setScopeType(form.getScopeType().trim().toUpperCase());
        form.setResetPeriod(form.getResetPeriod().trim().toUpperCase());
        form.setDescription(form.getDescription() == null || form.getDescription().isBlank()
                ? null
                : form.getDescription().trim());
        try {
            NumberScopeType.valueOf(form.getScopeType());
            NumberResetPeriod.valueOf(form.getResetPeriod());
        } catch (IllegalArgumentException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "流水作用域或重置周期无效");
        }
    }

    private OptionalInt validateConfiguration(String scope, String period, long startValue,
            List<NumberRuleSegmentEntity> segments, NumberReferenceDefinition definition) {
        NumberSegmentRenderer.requireScope(scope, definition);
        OptionalInt limit = NumberSegmentRenderer.validateForMaintenance(segments, definition,
                NumberResetPeriod.valueOf(period), startValue, mapper::maxOrganizationNumberLength);
        return NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE.equals(definition.referenceKey()) ? limit : OptionalInt.empty();
    }

    private NumberReferenceEntity requireReference(String referenceKey) {
        NumberReferenceEntity reference = referenceMapper.selectOne(new LambdaQueryWrapper<NumberReferenceEntity>()
                .eq(NumberReferenceEntity::getReferenceKey, referenceKey));
        if (reference == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "编号引用不存在");
        }
        return reference;
    }

    private NumberRuleEntity requireRule(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号规则ID不能为空");
        }
        List<NumberRuleEntity> rules = mapper.selectForUpdate(List.of(id));
        if (rules.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "编号规则不存在");
        }
        return rules.getFirst();
    }

    private static void requireEditable(NumberRuleEntity rule) {
        if (Boolean.TRUE.equals(rule.getManaged())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "该编号规则由已发布对象维护，请通过设计器或方案升级调整");
        }
    }

    private void requireVersion(NumberRuleEntity entity, Integer version) {
        if (version == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "乐观锁版本号不能为空");
        }
        if (!Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号规则已被其他用户修改");
        }
    }
}
