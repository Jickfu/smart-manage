package sm.domain.sys.base.menu.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import sm.domain.sys.base.common.enums.MenuLevelEnum;
import sm.domain.sys.base.menu.contract.MenuOwnership;
import sm.domain.sys.base.menu.converter.MenuConverter;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.menu.model.entity.MenuEntity;
import sm.domain.sys.base.menu.model.enums.MenuTargetTypeEnum;
import sm.domain.sys.base.menu.model.form.MenuSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;

/** 接收同一应用的新建或修改项。调用方持有应用锁，先保存分组，再将本地菜单编码解析为真实父级 ID。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class MenuArrangementService {
    private final MenuMapper mapper;
    private final MenuWriter writer;
    private final MenuConverter converter;
    private final MenuOwnership ownership;

    public record Entry(MenuSaveForm menu, String parentNumber, boolean enabled) {
    }

    /** 仅限本次应用锁和菜单行锁覆盖的目录，不跨事务缓存。 */
    record LockedCatalog(Map<Long, MenuEntity> menus, Set<Long> published, Set<Long> installed) {
    }

    /** 草稿会共享并回显，外链在序列化前就必须满足正式菜单的协议与凭据限制。 */
    public void checkDraftLinks(List<MenuSaveForm> forms) {
        for (var form : forms) {
            if (form.getTargetType() == MenuTargetTypeEnum.EXTERNAL_LINK || form.getExternalUrl() != null && !form.getExternalUrl().isBlank()) {
                MenuWriter.validateExternalUrl(form.getExternalUrl());
            }
        }
    }

    public List<Entry> snapshot(long appId, boolean lock) {
        var menus = read(appId, lock);
        var numbers = menus.stream().collect(Collectors.toMap(MenuEntity::getId, MenuEntity::getNumber));
        return menus.stream().map(menu -> new Entry(converter.toSaveForm(menu), numbers.get(menu.getParentId()), menu.getEnabled())).toList();
    }

    public void upsert(List<MenuSaveForm> forms, Map<String, String> parents, Map<String, Boolean> enabled) {
        requireTransaction();
        if (forms.isEmpty()) {
            return;
        }
        long appId = forms.getFirst().getAppId();
        var current = read(appId, true).stream().collect(Collectors.toMap(MenuEntity::getNumber, menu -> menu));
        var catalog = lockedCatalog(appId, current, forms);
        Map<String, Long> groups = new HashMap<>();
        current.values().stream().filter(menu -> menu.getLevel() == MenuLevelEnum.CATEGORY)
                .forEach(menu -> groups.put(menu.getNumber(), menu.getId()));
        var seen = new HashSet<String>();
        for (var form : forms.stream().sorted(Comparator.comparingInt(item -> item.getLevel().getCode())).toList()) {
            String number = form.getNumber();
            if (!seen.add(number) || !Objects.equals(appId, form.getAppId()) || enabled.get(number) == null) {
                throw new BizException(ResultEnum.PARAM_ERROR, "菜单编码重复、启用状态缺失或所属应用不一致");
            }
            var existing = current.get(number);
            if (existing == null
                    ? form.getId() != null
                    : !existing.getId().equals(form.getId()) || existing.getLevel() != form.getLevel()
                            || !existing.getVersion().equals(form.getVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "菜单已变化，请重新检查：" + number);
            }
            var parent = parents.get(number);
            if (parent != null && (!groups.containsKey(parent) || form.getLevel() == MenuLevelEnum.CATEGORY)) {
                throw new BizException(ResultEnum.PARAM_ERROR, "菜单上级不存在或层级不合法：" + number);
            }
            form.setParentId(parent == null ? 0L : groups.get(parent));
            if (existing != null && Objects.equals(existing.getEnabled(), enabled.get(number)) && converter.toSaveForm(existing).equals(form)) {
                continue;
            }
            var id = writer.save(form, enabled.get(number), catalog);
            if (form.getLevel() == MenuLevelEnum.CATEGORY) {
                groups.put(number, id);
            }
        }
    }

    private LockedCatalog lockedCatalog(long appId, Map<String, MenuEntity> current, List<MenuSaveForm> forms) {
        var published = mapper.publishedPages(appId).stream().collect(Collectors.toMap(MenuMapper.PublishedPage::featureId, page -> page.objectKey().replace('.', '/')));
        // 工作台提交整棵树，安装器只提交变动行。合并后检查最后一个登记入口，避免先改绑再补建与相反顺序结果不同。
        var merged = new HashMap<String, MenuSaveForm>();
        current.forEach((number, menu) -> merged.put(number, converter.toSaveForm(menu)));
        var required = publishedEntries(merged, published);
        forms.forEach(form -> merged.put(form.getNumber(), form));
        if (!publishedEntries(merged, published).containsAll(required)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, MenuWriter.LAST_PUBLISHED_ENTRY);
        }
        var locked = current.values().stream().collect(Collectors.toMap(MenuEntity::getId, menu -> menu));
        return new LockedCatalog(locked, published.keySet(), ownership.installedMenuIds(appId));
    }

    private static Set<Long> publishedEntries(Map<String, MenuSaveForm> menus, Map<Long, String> published) {
        var entries = new HashSet<Long>();
        for (var menu : menus.values()) {
            var key = published.get(menu.getFeatureId());
            if (key != null && menu.getTargetType() == MenuTargetTypeEnum.INTERNAL_PAGE && key.equals(menu.getComponent()) && ("/" + key).equals(menu.getPath())) {
                entries.add(menu.getFeatureId());
            }
        }
        return entries;
    }

    private List<MenuEntity> read(long appId, boolean lock) {
        if (lock) {
            requireTransaction();
            return mapper.lockForArrangement(appId);
        }
        return mapper.selectList(new LambdaQueryWrapper<MenuEntity>().eq(MenuEntity::getAppId, appId).orderByAsc(MenuEntity::getId));
    }

    private static void requireTransaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalStateException("菜单编排须在调用方的可写事务中执行");
        }
    }
}
