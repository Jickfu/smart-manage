package sm.domain.sys.base.org.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.entity.OrgEntity;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.model.form.OrgStatusForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 预览只读快照，正式命令在调用方事务内锁定并重新执行同一套检查。 */
@Component
@RequiredArgsConstructor
class OrgChangePolicy {
    private static final int PATH_LIMIT = 2000;
    private final OrgMapper mapper;

    record Structure(OrgEntity current, String namePath, String numberPath, List<Long> affectedIds, boolean changed,
            Integer targetParentVersion) {
    }

    record Targets(List<OrgEntity> organizations, Map<Long, OrgEntity> locked, List<Long> ids) {
    }

    Structure structure(OrgSaveForm form, boolean lock) {
        form.setName(form.getName().trim());
        form.setNumber(form.getNumber().trim());
        if (form.getName().contains("/") || form.getNumber().contains("/")) {
            throw new BizException(ResultEnum.PARAM_ERROR, "编码和名称不能包含路径分隔符 /");
        }
        Long id = form.getId();
        Long parentId = form.getParentId();
        // 预读仅判断锁范围。结构修改先取树锁，再将上级、当前组织和后代合并按 ID 升序锁定。
        if (lock && id != null) {
            OrgEntity snapshot = require(mapper.selectById(id));
            if (!isStructural(snapshot, form)) {
                OrgEntity current = require(mapper.selectForUpdate(List.of(id)).stream().findFirst().orElse(null));
                verifyEditable(current, form);
                if (isStructural(current, form)) {
                    throw conflict();
                }
                return new Structure(current, current.getNamePath(), current.getNumberPath(), List.of(id), false, null);
            }
        }
        if (lock) {
            mapper.lockTreeStructure();
        }
        List<OrgEntity> rows;
        if (id == null) {
            rows = parentId == null ? List.of() : mapper.selectForUpdate(List.of(parentId));
        } else {
            rows = mapper.selectStructure(id, parentId, lock);
        }
        Map<Long, OrgEntity> nodes = index(rows);
        OrgEntity current = id == null ? null : require(nodes.get(id));
        if (current != null) {
            verifyEditable(current, form);
        }
        Long numberOwner = mapper.selectNumberOwner(form.getNumber());
        if (numberOwner != null && !numberOwner.equals(id)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "该编码已被其他组织使用，历史编码仅原组织可重新使用");
        }
        OrgEntity parent = parentId == null ? null : require(nodes.get(parentId));
        Integer targetParentVersion = null;
        if (current != null && parent != null && !parentId.equals(current.getParentId())) {
            // 确认期间目标上级或其祖先可能已移动，源组织的版本无法反映这条目标路径的变化。
            targetParentVersion = parent.getVersion();
            if (lock && !targetParentVersion.equals(form.getTargetParentVersion())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "目标上级版本缺失或已变化，请重新预览后保存");
            }
        }
        validateParent(current, parent);
        validateType(form.getOrgType(), parent == null ? null : parent.getOrgType());
        String namePath = parent == null ? form.getName() : parent.getNamePath() + "/" + form.getName();
        String numberPath = parent == null ? form.getNumber() : parent.getNumberPath() + "/" + form.getNumber();
        checkPathLength(length(namePath), length(numberPath));
        List<Long> affected = new ArrayList<>();
        if (current != null) {
            int nameDelta = length(namePath) - length(current.getNamePath());
            int numberDelta = length(numberPath) - length(current.getNumberPath());
            for (OrgEntity node : rows) {
                if (node.getId().equals(parentId)) {
                    continue;
                }
                affected.add(node.getId());
                if (id.equals(node.getParentId())) {
                    validateType(node.getOrgType(), form.getOrgType());
                }
                // 子树所有路径只更换相同前缀。按 PostgreSQL 字符数计算，封存后代也要保留有效路径。
                checkPathLength(length(node.getNamePath()) + nameDelta, length(node.getNumberPath()) + numberDelta);
            }
        }
        return new Structure(current, namePath, numberPath, affected, current == null || isStructural(current, form), targetParentVersion);
    }

    Targets targets(OrgStatusForm form, OrgStatusAction action, boolean lock) {
        Set<Long> selectedIds = new LinkedHashSet<>();
        for (OrgStatusForm.Item item : form.items()) {
            if (!selectedIds.add(item.id())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "不能重复选择同一组织");
            }
        }
        Set<Long> scope = new LinkedHashSet<>(selectedIds);
        if (action == OrgStatusAction.UNARCHIVE) {
            // 与封存上级竞争同一行，预读只确定锁范围，实际层级和封存状态以下面的重读为准。
            for (OrgEntity selected : mapper.selectByIds(selectedIds)) {
                if (selected.getParentId() != null) {
                    scope.add(selected.getParentId());
                }
            }
        }
        Map<Long, OrgEntity> nodes = index(lock ? mapper.selectForUpdate(scope) : mapper.selectByIds(scope));
        List<OrgEntity> organizations = new ArrayList<>();
        for (OrgStatusForm.Item item : form.items()) {
            OrgEntity current = require(nodes.get(item.id()));
            if (!item.version().equals(current.getVersion())) {
                throw conflict();
            }
            organizations.add(current);
        }
        return new Targets(organizations, nodes, List.copyOf(selectedIds));
    }

    List<String> blockers(Targets targets, OrgStatusAction action, boolean enabledPrimary) {
        Set<String> messages = new LinkedHashSet<>();
        if (enabledPrimary && (action == OrgStatusAction.ARCHIVE || action == OrgStatusAction.DISABLE)) {
            messages.add("组织仍是启用用户的主职，请先调整用户主职或禁用用户");
        }
        Set<Long> selected = Set.copyOf(targets.ids());
        for (OrgEntity current : targets.organizations()) {
            if (action == OrgStatusAction.ENABLE && current.getArchived()) {
                messages.add("已封存组织不能启用");
            }
            if (action == OrgStatusAction.ARCHIVE && current.getArchived()) {
                messages.add("选择的组织中包含已封存组织");
            }
            if (action == OrgStatusAction.UNARCHIVE) {
                if (!current.getArchived()) {
                    messages.add("选择的组织中包含未封存组织");
                }
                Long parentId = current.getParentId();
                if (parentId != null && !selected.contains(parentId)) {
                    OrgEntity parent = targets.locked().get(parentId);
                    if (parent == null) {
                        throw conflict();
                    }
                    if (parent.getArchived()) {
                        messages.add("上级组织仍处于封存状态，不能解封");
                    }
                }
            }
        }
        if (action == OrgStatusAction.ARCHIVE && mapper.hasUnselectedChildren(targets.ids())) {
            messages.add("组织存在未封存下级，请先处理下级组织");
        }
        return List.copyOf(messages);
    }

    private static Map<Long, OrgEntity> index(List<OrgEntity> organizations) {
        Map<Long, OrgEntity> result = new HashMap<>();
        for (OrgEntity organization : organizations) {
            result.put(organization.getId(), organization);
        }
        return result;
    }

    private static OrgEntity require(OrgEntity organization) {
        if (organization == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "组织不存在");
        }
        return organization;
    }

    private static boolean isStructural(OrgEntity current, OrgSaveForm form) {
        return !Objects.equals(current.getParentId(), form.getParentId())
                || !Objects.equals(current.getNumber(), form.getNumber())
                || !Objects.equals(current.getName(), form.getName())
                || current.getOrgType() != form.getOrgType();
    }

    private static void verifyEditable(OrgEntity current, OrgSaveForm form) {
        if (form.getVersion() == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "修改组织时版本号不能为空");
        }
        if (!form.getVersion().equals(current.getVersion())) {
            throw conflict();
        }
        if (current.getArchived()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "已封存组织不能编辑");
        }
    }

    private static void validateParent(OrgEntity current, OrgEntity parent) {
        if (parent == null) {
            return;
        }
        if (parent.getArchived()) {
            throw new BizException(ResultEnum.PARAM_ERROR, "已封存组织不能作为上级组织");
        }
        if (current != null) {
            if (current.getId().equals(parent.getId())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "不能选择自身作为上级组织");
            }
            // 组织编码全局唯一且不含路径分隔符，带分隔符的完整前缀不会命中同名前缀的兄弟节点。
            if (parent.getNumberPath().startsWith(current.getNumberPath() + "/")) {
                throw new BizException(ResultEnum.PARAM_ERROR, "不能选择下级组织作为上级组织");
            }
        }
    }

    private static void validateType(OrgType type, OrgType parentType) {
        if (type == OrgType.GROUP && parentType != null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "集团只能作为顶级组织");
        }
        if (type == OrgType.COMPANY && parentType == OrgType.DEPARTMENT) {
            throw new BizException(ResultEnum.PARAM_ERROR, "公司不能设置在部门下");
        }
    }

    private static int length(String value) {
        return value.codePointCount(0, value.length());
    }

    private static void checkPathLength(int nameLength, int numberLength) {
        if (nameLength > PATH_LIMIT || numberLength > PATH_LIMIT) {
            throw new BizException(ResultEnum.PARAM_ERROR, "本组织或下级组织的长名称或长编码超过2000个字符，请缩短名称、编码或减少层级");
        }
    }

    static BizException conflict() {
        return new BizException(ResultEnum.DATA_CONFLICT, "组织已被其他用户修改，请刷新后重试");
    }
}
