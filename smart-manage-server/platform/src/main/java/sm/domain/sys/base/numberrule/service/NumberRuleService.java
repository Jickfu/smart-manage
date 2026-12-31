package sm.domain.sys.base.numberrule.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.basicdata.constant.BasicDataPermission;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.entity.NumberReferenceEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDefaultForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDeleteForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleListForm;
import sm.domain.sys.base.numberrule.model.form.NumberRulePreviewForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSaveForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleStatusForm;
import sm.domain.sys.base.numberrule.model.vo.NumberReferenceVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleOptionVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleSegmentVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleUsageVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleVO;
import sm.domain.sys.base.numberrule.model.vo.NumberVariableVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
public class NumberRuleService {
    private static final String USAGE_COUNT_SQL = "((CASE WHEN b.default_rule_key = a.rule_key THEN "
            + "CASE WHEN b.rule_source IS NOT NULL THEN 2 ELSE 1 END ELSE 0 END) + (SELECT count(*) FROM t_sys_basic_data_category "
            + "usage_category WHERE usage_category.number_rule_key = a.rule_key))";
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.of(
            "ruleKey", ListSqlQuery.string("a.rule_key", true),
            "name", ListSqlQuery.string("a.name", true),
            "featureName", ListSqlQuery.string("COALESCE(c.custom_name, c.default_name)", false),
            "pattern", ListSqlQuery.string("a.pattern", false),
            "scopeType", ListSqlQuery.enumeration("a.scope_type", false),
            "usageCount", ListSqlQuery.number(USAGE_COUNT_SQL, true),
            "defaultRule", ListSqlQuery.bool("COALESCE(b.default_rule_key = a.rule_key, false)", false),
            "enabled", ListSqlQuery.bool("a.enabled", false));
    private final NumberRuleMapper mapper;
    private final NumberReferenceMapper referenceMapper;
    private final NumberRuleSegmentMapper segmentMapper;
    private final NumberRuleTxService txService;
    private final NumberReferenceRegistry referenceRegistry;

    public PageData<NumberRuleVO> listPage(NumberRuleListForm form) {
        Page<NumberRuleVO> page = mapper.selectListPage(new Page<>(form.getPageNum(), form.getPageSize()),
                form, ListSqlQuery.of(form, LIST_FIELDS));
        return PageData.of(page.getTotal(), form.getPageNum(), form.getPageSize(), page.getRecords());
    }

    public NumberRuleVO detail(Long id) {
        if (id == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编号规则ID不能为空");
        }
        NumberRuleVO result = mapper.selectDetailById(id);
        if (result == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "编号规则不存在");
        }
        result.setSegments(listSegments(result.getRuleKey()).stream().map(this::toVO).toList());
        return result;
    }

    /** 分类详情需要回显手工模式仍然绑定的停用规则，不能从可选项反查。 */
    public NumberRuleEntity requireByKey(String ruleKey) {
        NumberRuleEntity rule = mapper.selectOne(new LambdaQueryWrapper<NumberRuleEntity>()
                .eq(NumberRuleEntity::getRuleKey, ruleKey));
        if (rule == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "编号规则不存在");
        }
        return rule;
    }

    public NumberRuleUsageVO usage(Long id) {
        NumberRuleVO rule = mapper.selectDetailById(id);
        if (rule == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "编号规则不存在");
        }
        boolean visible = StpUtil.hasPermission(BasicDataPermission.LIST);
        // 明细和统计使用同一批分类。无权查看分类时仅查询停用、删除所需的汇总数字。
        List<NumberRuleUsageVO.Category> categories = visible ? mapper.selectBoundCategories(rule.getRuleKey()) : List.of();
        NumberRuleMapper.CategoryCounts counts;
        if (visible) {
            int manual = (int) categories.stream().filter(category -> "MANUAL".equals(category.numberMode())).count();
            counts = new NumberRuleMapper.CategoryCounts(categories.size() - manual, manual);
        } else {
            counts = mapper.selectCategoryCounts(rule.getRuleKey());
        }
        return new NumberRuleUsageVO(rule.getDefaultRule(), rule.getReferenceName(), Boolean.TRUE.equals(rule.getManaged()),
                rule.getDefaultRule() && rule.getRuleSource() != null ? rule.getFeatureName() : null, rule.getHasCounter(),
                counts.automatic(), counts.manual(), visible, categories);
    }

    public List<NumberReferenceVO> references() {
        List<NumberReferenceVO> references = mapper.selectReferences();
        for (NumberReferenceVO reference : references) {
            NumberReferenceDefinition definition = referenceRegistry.require(reference.getReferenceKey(), reference.getFeatureKey(), reference.getDesignKind());
            if (!definition.featureKey().equals(reference.getFeatureKey())) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "编号引用与功能注册不一致");
            }
            // 前端新增时以首项为建议值。提供方声明的是集合，按业务分段优先，不依赖集合迭代顺序。
            reference.setAllowedScopes(definition.allowedScopes().stream()
                    .sorted(Comparator.comparing((NumberScopeType value) -> value == NumberScopeType.GLOBAL)
                            .thenComparing(Enum::name))
                    .map(Enum::name)
                    .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new)));
            List<sm.domain.sys.base.numberrule.contract.model.NumberVariableDefinition> variables = new ArrayList<>(definition.variables());
            variables.add(NumberRuleBuiltInVariables.SYSTEM_DATE);
            reference.setVariables(variables.stream()
                    .map(variable -> new NumberVariableVO(
                            variable.key(), variable.name(), variable.segmentType().name()))
                    .toList());
        }
        return references;
    }

    public List<NumberRuleOptionVO> options(String scopeType, String referenceKey) {
        LambdaQueryWrapper<NumberRuleEntity> query = new LambdaQueryWrapper<NumberRuleEntity>()
                .eq(NumberRuleEntity::getEnabled, true)
                .eq(scopeType != null && !scopeType.isBlank(), NumberRuleEntity::getScopeType,
                        scopeType == null ? null : scopeType.trim().toUpperCase())
                .eq(referenceKey != null && !referenceKey.isBlank(), NumberRuleEntity::getReferenceKey,
                        referenceKey == null ? null : referenceKey.trim())
                .orderByAsc(NumberRuleEntity::getName)
                .orderByAsc(NumberRuleEntity::getRuleKey);
        String defaultRuleKey = referenceKey == null || referenceKey.isBlank()
                ? null
                : java.util.Optional.ofNullable(referenceMapper.selectOne(
                        new LambdaQueryWrapper<NumberReferenceEntity>()
                                .eq(NumberReferenceEntity::getReferenceKey, referenceKey.trim())))
                        .map(NumberReferenceEntity::getDefaultRuleKey).orElse(null);
        return mapper.selectList(query).stream()
                .map(rule -> new NumberRuleOptionVO(rule.getId(), rule.getRuleKey(), rule.getReferenceKey(),
                        rule.getName(), rule.getScopeType(), rule.getPattern(),
                        rule.getRuleKey().equals(defaultRuleKey)))
                .toList();
    }

    public String preview(NumberRulePreviewForm form) {
        NumberReferenceDefinition definition = referenceRegistry.require(form.getReferenceKey());
        List<NumberRuleSegmentEntity> segments = NumberSegmentRenderer.toSegments(form.getSegments());
        return NumberSegmentRenderer.preview(segments, definition, form.getResetPeriod(), form.getSequenceValue(), mapper::maxOrganizationNumberLength);
    }

    @BizLog("保存编号规则")
    public Long save(NumberRuleSaveForm form) {
        return txService.save(form);
    }

    @BizLog("启用编号规则")
    public void enable(List<NumberRuleStatusForm.Item> items) {
        txService.updateEnabled(items, true);
    }

    @BizLog("停用编号规则")
    public void disable(List<NumberRuleStatusForm.Item> items) {
        txService.updateEnabled(items, false);
    }

    @BizLog("设置默认编号规则")
    public void setDefault(NumberRuleDefaultForm form) {
        txService.setDefault(form);
    }

    @BizLog("删除编号规则")
    public void delete(NumberRuleDeleteForm form) {
        txService.delete(form.getId(), form.getVersion());
    }

    private List<NumberRuleSegmentEntity> listSegments(String ruleKey) {
        return segmentMapper.selectList(new LambdaQueryWrapper<NumberRuleSegmentEntity>()
                .eq(NumberRuleSegmentEntity::getRuleKey, ruleKey)
                .orderByAsc(NumberRuleSegmentEntity::getSort));
    }

    private NumberRuleSegmentVO toVO(NumberRuleSegmentEntity segment) {
        return new NumberRuleSegmentVO(segment.getSort(), segment.getSegmentType(), segment.getValue(),
                segment.getFormat(), segment.getLength(), segment.getSeparator());
    }
}
