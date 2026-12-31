package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper.Grant;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillFieldAccessForm;
import sm.domain.sys.development.billdesign.model.vo.BillFieldAccessVO;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

/** 权限单独按本地版本替换。设计应用尚未上线时允许配置，运行查询仍需原有的上线授权。 */
@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillFieldAccessTxService {
    private final BillDesignMapper designs;
    private final BillFieldAccessMapper mapper;
    private final BillDefinitionCodec codec;

    public BillFieldAccessVO detail(String key) {
        BillChecks.parts(key);
        var release = designs.lockDesignRelease(key);
        check(release != null, "请先发布业务对象");
        return detail(codec.read(release.definition()), release.publishedVersion());
    }

    public BillFieldAccessVO save(BillFieldAccessForm form) {
        BillChecks.parts(form.objectKey());
        check(form.publishedVersion() != null && form.version() != null && form.fields() != null, "请提供发布版本、授权版本和受管字段");
        String key = form.objectKey();
        // 先取得设计行排他锁再核对设计快照。授权变更不影响设计草稿版本。
        current(mapper.advance(key, form.version(), form.publishedVersion()) == 1);
        var release = designs.lockDesignRelease(key);
        check(release != null, "请先发布业务对象");
        var model = codec.read(release.definition());
        var available = model.entities().stream().flatMap(entity -> entity.fields().stream()).map(BillDefinitionForm.Field::id).collect(Collectors.toSet());
        var roles = mapper.roles().stream().map(BillFieldAccessVO.Role::id).collect(Collectors.toSet());
        var changes = new ArrayList<Grant>();
        for (var field : form.fields()) {
            check(field != null && field.fieldId() != null && available.remove(field.fieldId()), "字段已失效或重复");
            check(field.readers() != null && field.writers() != null, "请提供只读与可写角色集合");
            var seen = new HashSet<Long>();
            for (Long id : field.readers()) {
                check(id != null && roles.contains(id) && seen.add(id), "只读角色不存在或重复");
                changes.add(new Grant(field.fieldId(), id, false));
            }
            for (Long id : field.writers()) {
                check(id != null && roles.contains(id) && seen.add(id), "可写角色不存在或与其他授权重复");
                changes.add(new Grant(field.fieldId(), id, true));
            }
            if (seen.isEmpty()) {
                changes.add(new Grant(field.fieldId(), null, false));
            }
        }
        mapper.clear(key);
        for (int start = 0; start < changes.size(); start += 500) {
            var batch = changes.subList(start, Math.min(start + 500, changes.size()));
            current(mapper.add(key, batch) == batch.size());
        }
        return detail(model, release.publishedVersion());
    }

    private BillFieldAccessVO detail(BillDefinitionForm model, int publishedVersion) {
        var key = model.objectKey();
        var grants = mapper.grants(key).stream().collect(Collectors.groupingBy(Grant::fieldId));
        var result = new ArrayList<BillFieldAccessVO.Field>();
        for (var entity : model.entities()) {
            for (var field : entity.fields()) {
                var rows = grants.getOrDefault(field.id(), List.of());
                result.add(new BillFieldAccessVO.Field(field.id(), entity.name(), field.key(), field.name(), !rows.isEmpty(), roleIds(rows, false), roleIds(rows, true)));
            }
        }
        return new BillFieldAccessVO(key, publishedVersion, mapper.version(key), mapper.roles(), result);
    }

    private static List<Long> roleIds(List<Grant> rows, boolean writable) {
        return rows.stream().filter(row -> row.writable() == writable).map(Grant::roleId).filter(Objects::nonNull).toList();
    }
}
