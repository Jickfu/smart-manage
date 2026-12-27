package sm.domain.sys.base.basicdata.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.alicp.jetcache.anno.CacheType;
import com.alicp.jetcache.anno.Cached;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.basicdata.converter.BasicDataConverter;
import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.entity.BasicDataCategoryEntity;
import sm.domain.sys.base.basicdata.model.entity.BasicDataItemEntity;
import sm.domain.sys.base.basicdata.model.form.BasicDataCategorySaveForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataCommandForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataListForm;
import sm.domain.sys.base.basicdata.model.vo.BasicDataCategoryVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataCreateNewDataVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataItemDetailVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataListVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataOptionVO;
import sm.domain.sys.base.basicdata.model.vo.BasicDataTreeVO;
import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.base.common.model.vo.ReferenceVO;
import sm.domain.sys.base.domain.model.entity.DomainEntity;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleOptionVO;
import sm.domain.sys.base.numberrule.service.NumberRuleService;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.query.ListSqlQuery;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

@Service
@RequiredArgsConstructor
public class BasicDataService {
    private static final Map<String, ListSqlQuery.Field> LIST_FIELDS = Map.ofEntries(
            Map.entry("number", ListSqlQuery.string("a.number", false)),
            Map.entry("name", ListSqlQuery.string("a.name", false)),
            Map.entry("namePath", ListSqlQuery.string("a.name_path", false)),
            Map.entry("numberPath", ListSqlQuery.string("a.number_path", false)),
            Map.entry("level", ListSqlQuery.number("a.level", false)),
            Map.entry("isLeaf", ListSqlQuery.bool("a.is_leaf", false)),
            Map.entry("enabled", ListSqlQuery.bool("a.enabled", false)),
            Map.entry("systemPreset", ListSqlQuery.bool("a.system_preset", false)),
            Map.entry("description", ListSqlQuery.string("a.description", false)));
    private final BasicDataCategoryMapper categoryMapper;
    private final BasicDataItemMapper itemMapper;
    private final DomainReferenceService domainReferenceService;
    private final BasicDataTxService txService;
    private final BasicDataConverter converter;
    private final NumberRuleService numberRuleService;

    public List<NumberRuleOptionVO> numberRuleOptions() {
        return numberRuleService.options("CATEGORY", NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE);
    }

    public List<BasicDataTreeVO> categoryTree() {
        List<BasicDataCategoryEntity> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<BasicDataCategoryEntity>().orderByAsc(BasicDataCategoryEntity::getNumber));
        Map<Long, List<BasicDataCategoryEntity>> categoriesByDomain = new LinkedHashMap<>();
        for (BasicDataCategoryEntity category : categories) {
            categoriesByDomain.computeIfAbsent(category.getDomainId(), ignored -> new ArrayList<>()).add(category);
        }
        List<DomainEntity> domains = domainReferenceService.findAll().stream()
                .sorted(java.util.Comparator.comparing(DomainEntity::getSeq).thenComparing(DomainEntity::getId))
                .toList();
        List<BasicDataTreeVO> tree = new ArrayList<>(domains.size());
        for (DomainEntity domain : domains) {
            List<BasicDataTreeVO> children = new ArrayList<>();
            for (BasicDataCategoryEntity category : categoriesByDomain.getOrDefault(domain.getId(), List.of())) {
                children.add(new BasicDataTreeVO("category:" + category.getId(), "category",
                        category.getId(), category.getNumber(), category.getVersion(), category.getSystemPreset(),
                        category.getName(), category.getEnabled(), List.of()));
            }
            tree.add(new BasicDataTreeVO("domain:" + domain.getId(), "domain", domain.getId(),
                    domain.getNumber(), null, null, domain.getName(), domain.getEnabled(), children));
        }
        return tree;
    }

    public BasicDataCategoryVO categoryDetail(Long id) {
        BasicDataCategoryEntity category = requireCategory(id);
        BasicDataCategoryVO result = converter.toCategoryVO(category);
        DomainEntity domain = domainReferenceService.require(category.getDomainId());
        result.setDomainName(domain.getName());
        // 手工分类允许绑定已停用规则，单独回显现有引用，不扩大新增时的可选范围。
        var rule = numberRuleService.requireByKey(category.getNumberRuleKey());
        result.setNumberRuleName(rule.getName());
        result.setNumberRuleEnabled(rule.getEnabled());
        return result;
    }

    public BasicDataCreateNewDataVO createNewData(Long categoryId) {
        BasicDataCategoryEntity category = requireCategory(categoryId);
        return new BasicDataCreateNewDataVO(category.getId(), category.getNumber(), category.getName(), category.getNumberMode());
    }

    public PageData<BasicDataListVO> listPage(BasicDataListForm form) {
        ListSqlQuery query = ListSqlQuery.of(form, LIST_FIELDS);
        long total = itemMapper.countList(form, query);
        long offset = (form.getPageNum() - 1L) * form.getPageSize();
        List<BasicDataListVO> records = offset < total ? itemMapper.selectListPage(form, query, offset) : List.of();
        return PageData.of(total, form.getPageNum(), form.getPageSize(), records);
    }

    public BasicDataItemDetailVO detail(Long id) {
        BasicDataItemEntity entity = requireItem(id);
        BasicDataItemDetailVO result = converter.toDetailVO(entity);
        BasicDataCategoryEntity category = requireCategory(entity.getCategoryId());
        result.setCategory(new ReferenceVO(category.getId(), category.getNumber(), category.getName()));
        if (entity.getParentId() != null) {
            BasicDataItemEntity parent = requireItem(entity.getParentId());
            result.setParent(new BasicDataOptionVO(parent.getId(), parent.getParentId(), parent.getNumber(), parent.getName(),
                    parent.getNamePath(), parent.getIsLeaf()));
        }
        return result;
    }

    public List<BasicDataOptionVO> parentOptions(Long categoryId, Long excludeId) {
        return itemMapper.selectParentOptions(categoryId, excludeId);
    }

    @Cached(cacheType = CacheType.REMOTE, name = BaseCacheName.BASIC_DATA_OPTIONS, key = "#number", expire = BaseCacheCatalog.BASIC_DATA_OPTIONS_SECONDS)
    public List<BasicDataOptionVO> getOptionsByNumber(String number) {
        BasicDataCategoryEntity category = categoryMapper.selectOne(
                new LambdaQueryWrapper<BasicDataCategoryEntity>().eq(BasicDataCategoryEntity::getNumber, number));
        if (category == null || !Boolean.TRUE.equals(category.getEnabled())) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料分类不存在或未启用");
        }
        return itemMapper.selectEffectiveLeaves(category.getId()).stream()
                .map(item -> new BasicDataOptionVO(item.id(), item.parentId(), item.number(), item.name(), item.namePath(), true))
                .toList();
    }

    @BizLog("保存基础资料分类")
    public Long saveCategory(BasicDataCategorySaveForm form) {
        return txService.saveCategory(form);
    }

    @BizLog("删除基础资料分类")
    public void deleteCategory(BasicDataCommandForm form) {
        txService.deleteCategory(form);
    }

    @BizLog("保存基础资料")
    public Long save(BasicDataItemSaveForm form) {
        return txService.saveItem(form);
    }

    @BizLog("删除基础资料")
    public void delete(BasicDataCommandForm form) {
        txService.deleteItem(form);
    }

    @BizLog("启用基础资料分类")
    public void enableCategory(BasicDataCommandForm form) {
        txService.updateCategoryEnabled(form, true);
    }

    @BizLog("禁用基础资料分类")
    public void disableCategory(BasicDataCommandForm form) {
        txService.updateCategoryEnabled(form, false);
    }

    @BizLog("启用基础资料")
    public void enable(List<BasicDataCommandForm> items) {
        txService.updateItemEnabled(items, true);
    }

    @BizLog("禁用基础资料")
    public void disable(List<BasicDataCommandForm> items) {
        txService.updateItemEnabled(items, false);
    }

    private BasicDataCategoryEntity requireCategory(Long id) {
        BasicDataCategoryEntity entity = id == null ? null : categoryMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料分类不存在");
        }
        return entity;
    }

    private BasicDataItemEntity requireItem(Long id) {
        BasicDataItemEntity entity = id == null ? null : itemMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料不存在");
        }
        return entity;
    }
}
