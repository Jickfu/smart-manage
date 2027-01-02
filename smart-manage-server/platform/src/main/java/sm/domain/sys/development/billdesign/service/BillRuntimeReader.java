package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 仅在单据事务中解析当前发布版本及操作授权，调用方持有共享锁直至命令结束。 */
@Component
@RequiredArgsConstructor
class BillRuntimeReader {
    private final CurrentUserContext user;
    private final UserAuthorizationAccessor authorization;
    private final BillDefinitionCodec codec;
    private final CodeBillCatalog codeBills;
    private final BillDesignMapper designs;
    private final BillFieldAccessService fieldAccess;

    record Access(BillDefinitionForm model, int version, long userId, long orgId, List<String> permissions, BillFieldAccess fields) {
    }

    Access access(String key, Integer version, String action) {
        BillChecks.parts(key);
        codeBills.requireAvailable(key);
        var actor = BillWorkflowIdentity.current();
        long userId = actor == null ? user.getUserId() : actor.userId();
        long orgId = actor == null ? user.getOrgId() : actor.orgId();
        // 共享锁贯穿整个命令，发布的排他锁与命令互斥。只解析当前发布记录，绝不读取草稿。
        var snapshot = designs.lockPublished(key);
        if (snapshot == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "单据尚未发布或应用不可用");
        }
        var model = codec.read(snapshot.definition());
        check(key.equals(model.objectKey()), "单据发布记录与目录不一致");
        boolean admin = actor == null ? user.isAdministrator() : actor.administrator();
        Set<String> grants = admin ? Set.of() : Set.copyOf(authorization.permissionNumbers(userId, orgId));
        String prefix = key.replace('.', ':') + ":";
        // 提交包含保存，编辑需要详情。运行页看到的可用操作和直接请求复用同一判定。
        boolean editable = admin || grants.contains(prefix + "save") && grants.contains(prefix + "detail");
        var custom = BillActions.custom(model).stream().filter(item -> editable && Boolean.TRUE.equals(item.enabled())).map(item -> item.permission());
        // 整批交换还需要详情权限，导入同时受制于原有保存入口。
        boolean readable = admin || grants.contains(prefix + "detail");
        var allowed = Stream.concat(Stream.of("listPage", "detail", "import", "export", "print"), Stream.concat(model.operations().stream(), custom))
                .filter(item -> admin || grants.contains(prefix + item))
                .filter(item -> !"export".equals(item) || readable)
                .filter(item -> !"print".equals(item) || readable && !model.hasMasterData())
                .filter(item -> !"import".equals(item) || editable && model.operations().contains("save"))
                .filter(item -> editable || !Set.of("save", "submit").contains(item)).toList();
        // 资料引用与维护分别授权。单据仍要求原有的列表、详情权限，引用不能扩大到单据权限。
        boolean referencing = "reference".equals(action);
        boolean permitted = referencing && model.hasMasterData()
                ? admin || grants.contains(prefix + "reference")
                : allowed.contains("listPage") && allowed.contains(referencing ? "detail" : action);
        if (!permitted) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "无权执行此单据操作");
        }
        if (version != null) {
            current(version.equals(snapshot.publishedVersion()));
        }
        return new Access(model, snapshot.publishedVersion(), userId, orgId, allowed,
                admin ? BillFieldAccess.UNRESTRICTED : fieldAccess.resolve(model, orgId, userId));
    }

    BillApprovalVO historical(BillApprovalVO snapshot) {
        return user.isAdministrator() ? snapshot : fieldAccess.historical(snapshot, user.getOrgId(), user.getUserId());
    }

    Access request(String key, Integer version, String action) {
        check(version != null, "请提供单据发布版本");
        return access(key, version, action);
    }

    /** 停用提示按实际占用的资料批量核对列表授权。应用停用后仍要保护原有关联，但不再公开数量。 */
    boolean canReadLists(Access access, Set<String> keys) {
        if (keys.isEmpty()) {
            return true;
        }
        var actor = BillWorkflowIdentity.current();
        boolean admin = actor == null ? user.isAdministrator() : actor.administrator();
        if (!admin) {
            var grants = Set.copyOf(authorization.permissionNumbers(access.userId(), access.orgId()));
            for (String key : keys) {
                if (!grants.contains(key.replace('.', ':') + ":listPage")) {
                    return false;
                }
            }
        }
        return designs.publishedVersions(keys).size() == keys.size();
    }

}
