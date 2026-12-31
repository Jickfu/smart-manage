package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillFieldAccess;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper.Access;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.vo.BillApprovalVO;
import sm.domain.sys.development.billdesign.model.vo.BillFieldAccessVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

@Service
@RequiredArgsConstructor
public class BillFieldAccessService {
    private final BillFieldAccessTxService tx;
    private final BillFieldAccessMapper mapper;
    private final BillDesignMapper designs;
    private final BillDefinitionCodec codec;

    @AdministratorOnly
    public BillFieldAccessVO detail(String objectKey) {
        return tx.detail(objectKey);
    }

    @AdministratorOnly
    @BizLog(value = "保存业务对象字段权限", recordRequest = false, recordResponse = false)
    public BillFieldAccessVO save(BillFieldAccessForm form) {
        return tx.save(form);
    }

    /** 投用检查按指定普通用户的当前任职解析。不能沿用发起检查的管理员身份。 */
    public BillFieldAccess forUser(String objectKey, long orgId, long userId) {
        var release = designs.designRelease(objectKey);
        check(release != null, "尚无可用的发布版本");
        return resolve(codec.read(release.definition()), orgId, userId);
    }

    /** 历史材料沿用当时的公式依赖和字段标识，但授权按本地当前角色实时解析。 */
    BillApprovalVO historical(BillApprovalVO snapshot, long orgId, long userId) {
        var release = mapper.historical(snapshot.definition().objectKey(), snapshot.publishedVersion());
        check(release != null, "未找到审批材料对应的发布版本");
        var model = codec.read(release);
        var targetKeys = model.entities().stream().flatMap(entity -> entity.fields().stream())
                .filter(field -> field.objectRef() != null).map(field -> field.objectRef().objectKey()).collect(Collectors.toSet());
        return BillFieldSecurity.approval(snapshot, resolve(model, orgId, userId), targets(targetKeys, orgId, userId, false));
    }

    /** 投用检查和历史材料批量核对目标字段授权。只读正式元数据，不通过当前应用状态或业务表获取历史值。 */
    Map<String, BillReferenceTarget> targets(Set<String> keys, long orgId, long userId, boolean administrator) {
        if (keys.isEmpty()) {
            return Map.of();
        }
        Map<String, List<Access>> permissions = administrator
                ? Map.of()
                : mapper.permissions(keys, orgId, userId).stream().collect(Collectors.groupingBy(Access::objectKey));
        var targets = new HashMap<String, BillReferenceTarget>();
        for (var release : mapper.releases(keys)) {
            check(release.definition() != null, "缺少正式业务对象 " + release.key());
            var model = codec.read(release.definition());
            check(release.key().equals(model.objectKey()), "资料发布记录与对象不一致");
            var policy = resolve(model, permissions.getOrDefault(release.key(), List.of()));
            targets.put(release.key(), new BillReferenceTarget(model, orgId, userId, policy));
        }
        return targets;
    }

    BillFieldAccess resolve(BillDefinitionForm model, long orgId, long userId) {
        return resolve(model, mapper.permissions(Set.of(model.objectKey()), orgId, userId));
    }

    private static BillFieldAccess resolve(BillDefinitionForm model, List<Access> permissions) {
        if (permissions.isEmpty()) {
            return BillFieldAccess.UNRESTRICTED;
        }
        var hidden = new HashSet<String>();
        var readOnly = new HashSet<String>();
        for (var permission : permissions) {
            if (!permission.readable()) {
                hidden.add(permission.fieldId());
            } else if (!permission.writable()) {
                readOnly.add(permission.fieldId());
            }
        }
        return BillFieldSecurity.derive(model, new BillFieldAccess(hidden, readOnly));
    }
}
