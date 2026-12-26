package sm.domain.sys.base.basicdata.service;

import java.util.List;

import com.alicp.jetcache.Cache;
import com.alicp.jetcache.CacheResult;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.BasicDataNumberMode;
import sm.domain.sys.base.basicdata.model.entity.BasicDataCategoryEntity;
import sm.domain.sys.base.basicdata.model.entity.BasicDataItemEntity;
import sm.domain.sys.base.basicdata.model.form.BasicDataCategorySaveForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataDeleteForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.domain.mapper.DomainMapper;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.domain.sys.base.numberrule.service.NumberGeneratorAccessor;
import sm.domain.sys.base.numberrule.service.NumberReferenceRegistry;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BasicDataTxServiceTests {
    private final BasicDataCategoryMapper categoryMapper = mock(BasicDataCategoryMapper.class);
    private final BasicDataItemMapper itemMapper = mock(BasicDataItemMapper.class);
    private final CacheHelper cacheHelper = mock(CacheHelper.class);
    private final NumberGeneratorAccessor numberGeneratorAccessor = mock(NumberGeneratorAccessor.class);
    private final BasicDataTxService txService = new BasicDataTxService(
            categoryMapper, itemMapper,
            new sm.domain.sys.base.domain.service.DomainReferenceService(mock(DomainMapper.class)), cacheHelper,
            numberGeneratorAccessor);

    @BeforeAll
    static void initializeMybatisMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "category-test"),
                BasicDataCategoryEntity.class);
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "item-test"),
                BasicDataItemEntity.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void editingCategoryInvalidatesEachDistinctNumberEvenWhenAnEarlierRemovalFails() {
        var service = new BasicDataTxService(categoryMapper, itemMapper, mock(DomainReferenceService.class),
                cacheHelper, numberGeneratorAccessor);
        var category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setVersion(0);
        category.setNumber("old");
        when(categoryMapper.selectById(1L)).thenReturn(category);
        when(categoryMapper.updateById(category)).thenReturn(1);
        var form = new BasicDataCategorySaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setNumber("old");
        form.setName("地区");
        form.setNumberRuleKey("rule");
        form.setNumberMode("MANUAL");
        var definition = BaseCacheCatalog.BASIC_DATA_OPTIONS;
        Cache<Object, Object> cache = mock(Cache.class);
        when(cacheHelper.getCache(definition.name(), definition.cacheType(), definition.expireSeconds())).thenReturn(cache);
        when(cache.REMOVE("old")).thenReturn(CacheResult.SUCCESS_WITHOUT_MSG).thenThrow(new IllegalStateException("Redis unavailable"));
        when(cache.REMOVE("new")).thenReturn(CacheResult.SUCCESS_WITHOUT_MSG);

        service.saveCategory(form);
        verify(cache).REMOVE("old");
        form.setNumber("new");
        service.saveCategory(form);
        verify(cache, times(2)).REMOVE("old");
        verify(cache).REMOVE("new");
    }

    @Test
    @SuppressWarnings("unchecked")
    void categoryBindingChecksTheActualCodeOnlyWhenIncludedInAutomaticNumbers() {
        var rules = mock(NumberRuleMapper.class);
        var segments = mock(NumberRuleSegmentMapper.class);
        var registry = new NumberReferenceRegistry(List.of(new BasicDataNumberReferenceProvider()));
        var accessor = new NumberGeneratorAccessor(rules, mock(NumberReferenceMapper.class), segments, registry, null);
        var service = new BasicDataTxService(categoryMapper, itemMapper, mock(DomainReferenceService.class),
                cacheHelper, accessor);
        var rule = new NumberRuleEntity();
        rule.setReferenceKey(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE);
        rule.setScopeType("CATEGORY");
        rule.setResetPeriod("NEVER");
        rule.setEnabled(true);
        rule.setStartValue(1L);
        when(rules.selectForShare("rule")).thenReturn(rule);
        var category = new NumberRuleSegmentEntity();
        category.setSegmentType("VARIABLE");
        category.setValue("category.number");
        category.setSort(1);
        var sequence = new NumberRuleSegmentEntity();
        sequence.setSegmentType("SEQUENCE");
        sequence.setSort(2);
        sequence.setLength(1);
        when(segments.selectList(any())).thenReturn(List.of(category, sequence));
        var form = new BasicDataCategorySaveForm();
        form.setName("区域");
        form.setNumber("north/east");
        form.setNumberRuleKey("rule");
        form.setNumberMode("AUTO_LOCKED");
        when(categoryMapper.insert(isA(BasicDataCategoryEntity.class))).thenAnswer(invocation -> {
            invocation.<BasicDataCategoryEntity>getArgument(0).setId(1L);
            return 1;
        });
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));
        assertTrue(assertThrows(BizException.class, () -> service.saveCategory(form)).getMessage().contains("路径分隔符"));
        form.setNumber("N".repeat(63));
        assertEquals(1L, service.saveCategory(form));
        form.setNumber("N".repeat(64));
        assertTrue(assertThrows(BizException.class, () -> service.saveCategory(form)).getMessage().contains("64个字符"));
        form.setNumberMode("MANUAL");
        assertEquals(1L, service.saveCategory(form));
        form.setNumberMode("AUTO_DEFAULT");
        sequence.setSort(1);
        when(segments.selectList(any())).thenReturn(List.of(sequence));
        assertEquals(1L, service.saveCategory(form));
    }

    @Test
    void deletingNonLeafItemIsRejected() {
        BasicDataItemEntity item = item(10L, null, false);
        item.setVersion(2);
        when(itemMapper.selectById(10L)).thenReturn(item);
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        BasicDataDeleteForm form = new BasicDataDeleteForm();
        form.setId(10L);
        form.setVersion(2);

        assertThrows(BizException.class, () -> txService.deleteItem(form));

        verify(itemMapper, never()).delete(any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creatingChildMarksParentAsNonLeaf() {
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setNumber("industry");
        category.setNumberMode(BasicDataNumberMode.AUTO_DEFAULT.name());
        BasicDataItemEntity parent = item(10L, null, true);
        parent.setLevel(1);
        parent.setNumberPath("A");
        parent.setNamePath("农业");
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        when(itemMapper.selectById(10L)).thenReturn(parent);
        when(itemMapper.selectCount(any())).thenReturn(0L, 1L);
        when(itemMapper.insert(isA(BasicDataItemEntity.class))).thenAnswer(invocation -> {
            BasicDataItemEntity inserted = invocation.getArgument(0);
            inserted.setId(11L);
            return 1;
        });
        when(itemMapper.updateById(isA(BasicDataItemEntity.class))).thenReturn(1);
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));

        txService.saveItem(saveForm(10L));

        assertFalse(parent.getIsLeaf());
        verify(itemMapper).updateById(parent);
    }

    @Test
    @SuppressWarnings("unchecked")
    void automaticNumberSkipsManuallyOccupiedSequence() {
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setNumber("industry");
        category.setNumberMode(BasicDataNumberMode.AUTO_DEFAULT.name());
        category.setNumberRuleKey("sys/base/basic-data-item");
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        when(numberGeneratorAccessor.nextNumber(any(), any(), any())).thenReturn("BD-0001", "BD-0002", "BD-0003");
        when(itemMapper.selectCount(any())).thenReturn(1L, 2L, 1L, 0L);
        when(itemMapper.insert(isA(BasicDataItemEntity.class))).thenReturn(1);
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));
        BasicDataItemSaveForm form = saveForm(null);
        form.setNumber(null);

        txService.saveItem(form);

        assertEquals("BD-0003", form.getNumber());
    }

    @Test
    @SuppressWarnings("unchecked")
    void autoDefaultGeneratesNumberOnlyWhenNewItemLeavesItBlank() {
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setNumber("industry");
        category.setNumberMode(BasicDataNumberMode.AUTO_DEFAULT.name());
        category.setNumberRuleKey("sys/base/basic-data-item");
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        when(numberGeneratorAccessor.nextNumber(any(), any(), any())).thenReturn("BD-0001");
        when(itemMapper.selectCount(any())).thenReturn(0L);
        when(itemMapper.insert(isA(BasicDataItemEntity.class))).thenAnswer(invocation -> {
            BasicDataItemEntity inserted = invocation.getArgument(0);
            inserted.setId(12L);
            return 1;
        });
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));
        BasicDataItemSaveForm form = saveForm(null);
        form.setNumber(null);

        assertEquals(12L, txService.saveItem(form));

        verify(numberGeneratorAccessor).nextNumber(any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void savingDisabledItemKeepsEnabledState() {
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setNumber("industry");
        category.setNumberMode(BasicDataNumberMode.MANUAL.name());
        BasicDataItemEntity existing = item(10L, null, true);
        existing.setEnabled(false);
        existing.setVersion(2);
        existing.setNumber("A01");
        existing.setName("原名称");
        existing.setNumberPath("A01");
        existing.setNamePath("原名称");
        existing.setLevel(1);
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        when(itemMapper.selectById(10L)).thenReturn(existing);
        when(itemMapper.selectCount(any())).thenReturn(0L);
        when(itemMapper.updateById(existing)).thenReturn(1);
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));
        BasicDataItemSaveForm form = saveForm(null);
        form.setId(10L);
        form.setVersion(2);

        txService.saveItem(form);

        assertFalse(existing.getEnabled());
    }

    @Test
    @SuppressWarnings("unchecked")
    void creatingItemDefaultsToEnabled() {
        BasicDataCategoryEntity category = new BasicDataCategoryEntity();
        category.setId(1L);
        category.setNumber("industry");
        category.setNumberMode(BasicDataNumberMode.MANUAL.name());
        when(categoryMapper.selectForUpdate(1L)).thenReturn(category);
        when(itemMapper.selectCount(any())).thenReturn(0L);
        when(itemMapper.insert(isA(BasicDataItemEntity.class))).thenAnswer(invocation -> {
            BasicDataItemEntity inserted = invocation.getArgument(0);
            inserted.setId(13L);
            assertTrue(inserted.getEnabled());
            return 1;
        });
        when(cacheHelper.getCache(any(), any(), anyLong())).thenReturn(mock(Cache.class));

        txService.saveItem(saveForm(null));

        verify(itemMapper).insert(isA(BasicDataItemEntity.class));
    }

    private BasicDataItemSaveForm saveForm(Long parentId) {
        BasicDataItemSaveForm form = new BasicDataItemSaveForm();
        form.setCategoryId(1L);
        form.setParentId(parentId);
        form.setNumber("A01");
        form.setName("谷物种植");
        return form;
    }

    private BasicDataItemEntity item(Long id, Long parentId, boolean isLeaf) {
        BasicDataItemEntity item = new BasicDataItemEntity();
        item.setId(id);
        item.setCategoryId(1L);
        item.setParentId(parentId);
        item.setIsLeaf(isLeaf);
        item.setEnabled(true);
        item.setSystemPreset(false);
        return item;
    }
}
