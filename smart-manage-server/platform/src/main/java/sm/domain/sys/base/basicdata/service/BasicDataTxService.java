package sm.domain.sys.base.basicdata.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.BasicDataNumberMode;
import sm.domain.sys.base.basicdata.model.entity.BasicDataCategoryEntity;
import sm.domain.sys.base.basicdata.model.entity.BasicDataItemEntity;
import sm.domain.sys.base.basicdata.model.form.BasicDataCategorySaveForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataCommandForm;
import sm.domain.sys.base.basicdata.model.form.BasicDataItemSaveForm;
import sm.domain.sys.base.common.constant.BaseCacheCatalog;
import sm.domain.sys.base.common.helper.BaseCacheInvalidator;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.domain.sys.base.numberrule.service.NumberGeneratorAccessor;
import sm.system.exception.BizException;
import sm.system.helper.CacheHelper;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BasicDataTxService {
    private static final String PATH_SEPARATOR = "/";
    private static final int NUMBER_PATH_LIMIT = 1000;
    private static final int NAME_PATH_LIMIT = 2000;

    private final BasicDataCategoryMapper categoryMapper;
    private final BasicDataItemMapper itemMapper;
    private final DomainReferenceService domainReferenceService;
    private final CacheHelper cacheHelper;
    private final NumberGeneratorAccessor numberGeneratorAccessor;
    private final CurrentUserContext currentUserContext;

    public Long saveCategory(BasicDataCategorySaveForm form) {
        normalizeCategory(form);
        domainReferenceService.require(form.getDomainId());
        BasicDataCategoryEntity entity;
        if (form.getId() == null) {
            if (categoryMapper.exists(new LambdaQueryWrapper<BasicDataCategoryEntity>()
                    .eq(BasicDataCategoryEntity::getNumber, form.getNumber()))) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "基础资料分类编码已存在");
            }
            entity = new BasicDataCategoryEntity();
            entity.setNumber(form.getNumber());
            entity.setEnabled(true);
            entity.setSystemPreset(false);
        } else {
            entity = requireCategory(form.getId());
            requireVersion(entity.getVersion(), form.getVersion(), "基础资料分类");
            // 分类编码被业务和开放接口长期引用，创建后不得更换。
            if (!entity.getNumber().equals(form.getNumber())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "基础资料分类编码创建后不能修改");
            }
        }

        entity.setDomainId(form.getDomainId());
        entity.setName(form.getName());
        entity.setDescription(form.getDescription());
        entity.setNumberMode(form.getNumberMode());
        entity.setNumberRuleKey(form.getNumberRuleKey());
        int affected = form.getId() == null ? categoryMapper.insert(entity) : categoryMapper.updateById(entity);
        if (affected != 1) {
            throw conflict("基础资料分类");
        }
        invalidateAfterCommit(entity.getNumber());
        return entity.getId();
    }

    public void updateCategoryEnabled(BasicDataCommandForm form, boolean enabled) {
        BasicDataCategoryEntity category = requireLockedCategory(form.id());
        requireVersion(category.getVersion(), form.version(), "基础资料分类");
        if (Objects.equals(category.getEnabled(), enabled)) {
            return;
        }
        category.setEnabled(enabled);
        if (categoryMapper.updateById(category) != 1) {
            throw conflict("基础资料分类");
        }
        invalidateAfterCommit(category.getNumber());
    }

    public void deleteCategory(BasicDataCommandForm form) {
        BasicDataCategoryEntity entity = requireLockedCategory(form.id());
        requireVersion(entity.getVersion(), form.version(), "基础资料分类");
        if (Boolean.TRUE.equals(entity.getSystemPreset())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统预置分类不能删除");
        }
        if (itemMapper.selectCount(new LambdaQueryWrapper<BasicDataItemEntity>()
                .eq(BasicDataItemEntity::getCategoryId, entity.getId())) > 0) {
            throw new BizException(ResultEnum.PARAM_ERROR, "分类下存在基础资料，不能删除");
        }
        int affected = categoryMapper.delete(new LambdaQueryWrapper<BasicDataCategoryEntity>()
                .eq(BasicDataCategoryEntity::getId, form.id())
                .eq(BasicDataCategoryEntity::getVersion, form.version()));
        if (affected != 1) {
            throw conflict("基础资料分类");
        }
        invalidateAfterCommit(entity.getNumber());
    }

    public Long saveItem(BasicDataItemSaveForm form) {
        normalizeItem(form);
        // 分类行是整棵树的事务互斥点，串行化父子关系、物化路径与叶子标记更新。
        BasicDataCategoryEntity category = requireLockedCategory(form.getCategoryId());
        BasicDataItemEntity oldEntity = form.getId() == null ? null : requireItem(form.getId());
        if (oldEntity != null) {
            requireVersion(oldEntity.getVersion(), form.getVersion(), "基础资料");
            if (!oldEntity.getCategoryId().equals(form.getCategoryId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "基础资料不能跨分类移动");
            }
        }
        form.setNumber(resolveItemNumber(form, category, oldEntity));
        validateItemNumberAndName(form);
        BasicDataItemEntity parent = validateParent(form, oldEntity);
        BasicDataItemEntity entity = oldEntity == null ? new BasicDataItemEntity() : oldEntity;
        Long oldParentId = oldEntity == null ? null : oldEntity.getParentId();
        String oldNumberPath = oldEntity == null ? null : oldEntity.getNumberPath();
        String oldNamePath = oldEntity == null ? null : oldEntity.getNamePath();
        int oldLevel = oldEntity == null ? 0 : oldEntity.getLevel();
        entity.setCategoryId(form.getCategoryId());
        entity.setParentId(form.getParentId());
        entity.setNumber(form.getNumber());
        entity.setName(form.getName());
        entity.setDescription(form.getDescription());
        entity.setSort(form.getSort() == null ? 0 : form.getSort());
        // 可用状态只允许通过独立启停命令修改；普通保存不得重新启用已禁用资料。
        if (oldEntity == null) {
            entity.setEnabled(true);
        }
        entity.setSystemPreset(oldEntity != null && Boolean.TRUE.equals(oldEntity.getSystemPreset()));
        entity.setLevel(parent == null ? 1 : parent.getLevel() + 1);
        entity.setNumberPath(joinPath(parent == null ? null : parent.getNumberPath(), entity.getNumber()));
        entity.setNamePath(joinPath(parent == null ? null : parent.getNamePath(), entity.getName()));
        validatePathLengths(entity);
        if (oldEntity == null) {
            entity.setIsLeaf(true);
        }
        int affected = oldEntity == null ? itemMapper.insert(entity) : itemMapper.updateById(entity);
        if (affected != 1) {
            throw conflict("基础资料");
        }

        if (oldEntity != null && !Boolean.TRUE.equals(entity.getIsLeaf())
                && (!Objects.equals(oldNumberPath, entity.getNumberPath())
                        || !Objects.equals(oldNamePath, entity.getNamePath()) || oldLevel != entity.getLevel())) {
            var paths = itemMapper.refreshDescendantPaths(entity, NUMBER_PATH_LIMIT, NAME_PATH_LIMIT);
            if (paths.tooLong()) {
                throw pathTooLong();
            }
            if (paths.expected() != paths.updated()) {
                throw conflict("下级基础资料");
            }
        }
        if (!Objects.equals(oldParentId, entity.getParentId())) {
            refreshLeaf(oldParentId);
            refreshLeaf(entity.getParentId());
        }
        invalidateAfterCommit(category.getNumber());
        return entity.getId();
    }

    public void deleteItem(BasicDataCommandForm form) {
        BasicDataItemEntity entity = requireItem(form.id());
        BasicDataCategoryEntity category = requireLockedCategory(entity.getCategoryId());
        // 等待分类锁期间节点可能已变化，必须在获得锁后重新读取并校验。
        entity = requireItem(form.id());
        requireVersion(entity.getVersion(), form.version(), "基础资料");
        if (Boolean.TRUE.equals(entity.getSystemPreset())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "系统预置基础资料不能删除");
        }
        if (!Boolean.TRUE.equals(entity.getIsLeaf())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "非叶子基础资料不能删除，请先处理下级资料");
        }
        int affected = itemMapper.delete(new LambdaQueryWrapper<BasicDataItemEntity>()
                .eq(BasicDataItemEntity::getId, form.id())
                .eq(BasicDataItemEntity::getVersion, form.version()));
        if (affected != 1) {
            throw conflict("基础资料");
        }
        refreshLeaf(entity.getParentId());
        invalidateAfterCommit(category.getNumber());
    }

    public void updateItemEnabled(List<BasicDataCommandForm> items, boolean enabled) {
        if (items == null || items.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "请选择基础资料");
        }
        Map<Long, Integer> versions = new HashMap<>();
        for (BasicDataCommandForm item : items) {
            if (item == null || item.id() == null || item.version() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "基础资料ID和版本不能为空");
            }
            if (versions.put(item.id(), item.version()) != null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "请勿重复选择同一基础资料");
            }
        }
        List<BasicDataCategoryEntity> categories = categoryMapper.lockItemCategories(versions.keySet());
        List<BasicDataItemEntity> targets = itemMapper.selectByIds(versions.keySet());
        if (targets.size() != versions.size()) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料不存在，请刷新后重试");
        }
        // 同状态也须核对用户确认的快照，批内任一项过期即拒绝整批操作。
        Set<Long> changedCategories = new HashSet<>();
        List<BasicDataItemEntity> changed = new ArrayList<>();
        for (BasicDataItemEntity target : targets) {
            requireVersion(target.getVersion(), versions.get(target.getId()), "基础资料");
            if (!Objects.equals(target.getEnabled(), enabled)) {
                changed.add(target);
                changedCategories.add(target.getCategoryId());
            }
        }
        if (changed.isEmpty()) {
            return;
        }
        Long updateUser = currentUserContext.isLogin() ? currentUserContext.getUserId() : null;
        if (itemMapper.updateEnabled(changed, enabled, LocalDateTime.now(), updateUser) != changed.size()) {
            throw conflict("基础资料");
        }
        List<String> numbers = categories.stream()
                .filter(category -> changedCategories.contains(category.getId()))
                .map(BasicDataCategoryEntity::getNumber).toList();
        BaseCacheInvalidator.afterCommit(cacheHelper, BaseCacheCatalog.BASIC_DATA_OPTIONS, numbers);
    }

    private BasicDataItemEntity validateParent(BasicDataItemSaveForm form, BasicDataItemEntity oldEntity) {
        if (form.getParentId() == null) {
            return null;
        }
        if (form.getParentId().equals(form.getId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不能选择自身作为上级基础资料");
        }
        BasicDataItemEntity parent = requireItem(form.getParentId());
        if (!parent.getCategoryId().equals(form.getCategoryId())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "上级基础资料必须属于同一分类");
        }
        // 分类内编码唯一，且禁止包含路径分隔符。持有分类锁时可以按完整路径段判断后代。
        if (oldEntity != null && parent.getNumberPath().startsWith(oldEntity.getNumberPath() + PATH_SEPARATOR)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "不能选择下级资料作为上级");
        }
        return parent;
    }

    private void validatePathLengths(BasicDataItemEntity entity) {
        String numberPath = entity.getNumberPath();
        String namePath = entity.getNamePath();
        // PostgreSQL varchar 限制字符数，补充平面的字符按一个码点计算。
        if (numberPath.codePointCount(0, numberPath.length()) > NUMBER_PATH_LIMIT
                || namePath.codePointCount(0, namePath.length()) > NAME_PATH_LIMIT) {
            throw pathTooLong();
        }
    }

    private BizException pathTooLong() {
        return new BizException(ResultEnum.PARAM_ERROR, "当前资料或下级资料路径过长，长编码最多"
                + NUMBER_PATH_LIMIT + "个字符，长名称最多" + NAME_PATH_LIMIT + "个字符");
    }

    private void refreshLeaf(Long id) {
        // is_leaf 是有效资料选择的业务字段，不能依赖异步修复或前端传值。
        if (id == null) {
            return;
        }
        BasicDataItemEntity parent = itemMapper.selectById(id);
        if (parent == null) {
            return;
        }
        boolean isLeaf = itemMapper.selectCount(new LambdaQueryWrapper<BasicDataItemEntity>()
                .eq(BasicDataItemEntity::getParentId, id)) == 0;
        if (!Objects.equals(parent.getIsLeaf(), isLeaf)) {
            parent.setIsLeaf(isLeaf);
            if (itemMapper.updateById(parent) != 1) {
                throw conflict("上级基础资料");
            }
        }
    }

    private void normalizeCategory(BasicDataCategorySaveForm form) {
        form.setNumber(form.getNumber().trim());
        form.setName(form.getName().trim());
        form.setDescription(trimToNull(form.getDescription()));
        form.setNumberMode(form.getNumberMode().trim().toUpperCase());
        form.setNumberRuleKey(form.getNumberRuleKey().trim());
        BasicDataNumberMode numberMode;
        try {
            numberMode = BasicDataNumberMode.valueOf(form.getNumberMode());
        } catch (IllegalArgumentException exception) {
            throw new BizException(ResultEnum.PARAM_ERROR, "基础资料编号模式无效");
        }
        numberGeneratorAccessor.validateCategoryRule(form.getNumberRuleKey(), form.getNumber(),
                numberMode != BasicDataNumberMode.MANUAL);
    }

    private void normalizeItem(BasicDataItemSaveForm form) {
        form.setNumber(trimToNull(form.getNumber()));
        form.setName(form.getName().trim());
        form.setDescription(trimToNull(form.getDescription()));
    }

    private String resolveItemNumber(BasicDataItemSaveForm form, BasicDataCategoryEntity category,
            BasicDataItemEntity oldEntity) {
        BasicDataNumberMode numberMode;
        try {
            numberMode = BasicDataNumberMode.valueOf(category.getNumberMode());
        } catch (RuntimeException exception) {
            throw new BizException(ResultEnum.PERSISTENCE_ERROR, "基础资料分类编号模式无效");
        }
        if (oldEntity != null && numberMode == BasicDataNumberMode.AUTO_LOCKED) {
            if (form.getNumber() != null && !oldEntity.getNumber().equals(form.getNumber())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "自动锁定模式不允许修改基础资料编码");
            }
            return oldEntity.getNumber();
        }
        boolean automatic = oldEntity == null && (numberMode == BasicDataNumberMode.AUTO_LOCKED
                || numberMode == BasicDataNumberMode.AUTO_DEFAULT && form.getNumber() == null);
        if (!automatic) {
            if (form.getNumber() == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "基础资料编码不能为空");
            }
            if (numberExists(form, form.getNumber())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "同一分类下基础资料编码不能重复");
            }
            return form.getNumber();
        }

        // 分类已加锁，手工占用的流水随本次保存一起跳过。首次撞号才统计重试上限。
        String number = nextItemNumber(category);
        if (!numberExists(form, number)) {
            return number;
        }
        long existing = itemMapper.selectCount(new LambdaQueryWrapper<BasicDataItemEntity>()
                .eq(BasicDataItemEntity::getCategoryId, category.getId()));
        for (long attempt = 0; attempt < existing; attempt++) {
            number = nextItemNumber(category);
            if (!numberExists(form, number)) {
                return number;
            }
        }
        throw new BizException(ResultEnum.DATA_CONFLICT, "基础资料自动编号连续重复，请检查编号规则");
    }

    private String nextItemNumber(BasicDataCategoryEntity category) {
        return numberGeneratorAccessor.nextNumber(NumberRuleKeys.BASIC_DATA_ITEM_REFERENCE,
                category.getNumberRuleKey(), NumberGenerationContext.forCategory(category.getId()));
    }

    private boolean numberExists(BasicDataItemSaveForm form, String number) {
        return itemMapper.selectCount(new LambdaQueryWrapper<BasicDataItemEntity>()
                .eq(BasicDataItemEntity::getCategoryId, form.getCategoryId())
                .eq(BasicDataItemEntity::getNumber, number)
                .ne(form.getId() != null, BasicDataItemEntity::getId, form.getId())) > 0;
    }

    private void validateItemNumberAndName(BasicDataItemSaveForm form) {
        if (form.getNumber().contains(PATH_SEPARATOR) || form.getName().contains(PATH_SEPARATOR)) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编码和名称不能包含路径分隔符 /");
        }
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private String joinPath(String parentPath, String value) {
        return parentPath == null ? value : parentPath + PATH_SEPARATOR + value;
    }

    private void requireVersion(Integer current, Integer requested, String label) {
        if (requested == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "修改" + label + "时版本号不能为空");
        }
        if (!Objects.equals(current, requested)) {
            throw conflict(label);
        }
    }

    private BizException conflict(String label) {
        return new BizException(ResultEnum.DATA_CONFLICT, label + "已被其他用户修改，请刷新后重试");
    }

    private BasicDataCategoryEntity requireCategory(Long id) {
        BasicDataCategoryEntity entity = categoryMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料分类不存在");
        }
        return entity;
    }

    private BasicDataCategoryEntity requireLockedCategory(Long id) {
        BasicDataCategoryEntity entity = id == null ? null : categoryMapper.selectForUpdate(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料分类不存在");
        }
        return entity;
    }

    private BasicDataItemEntity requireItem(Long id) {
        BasicDataItemEntity entity = itemMapper.selectById(id);
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料不存在");
        }
        return entity;
    }

    private void invalidateAfterCommit(String number) {
        BaseCacheInvalidator.afterCommit(cacheHelper, BaseCacheCatalog.BASIC_DATA_OPTIONS, List.of(number));
    }
}
