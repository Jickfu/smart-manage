package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

/** 设计器和应用方案复用同一份草稿校验、发布快照和乐观锁。事务由调用方持有。 */
@Component
@RequiredArgsConstructor
class ConversionWriter {
    private final BillConversionMapper mapper;
    private final CurrentUserContext user;
    private final JsonMapper json;
    private final ConversionCompiler compiler;
    private final ConversionPlanning planning;

    static void checkIdentity(String number, String name) {
        check(number != null && number.matches("[a-z][A-Za-z0-9_]{0,63}"), "规则编码须以小写字母开头，限64位英文字母、数字和下划线");
        check(name != null && !name.isBlank() && !name.contains("\0") && name.length() <= 100, "请填写100字以内的规则名称");
    }

    String validateDraft(ConversionSnapshot snapshot) {
        compiler.validateDraft(snapshot.rule(), snapshot.source(), snapshot.target());
        String draft = json.writeValueAsString(snapshot);
        check(draft.length() <= 2_000_000, "转换规则内容过大");
        return draft;
    }

    BillConversionEntity save(ConversionSaveForm request) {
        checkIdentity(request.number(), request.name());
        // 与下推和整包安装保持相同顺序，先锁规则再锁两端单据，避免发布与安装互相等待。
        if (request.id() == null) {
            check(request.version() == null, "新建规则不能指定版本");
            mapper.reserve(request.number());
        }
        var existing = request.id() == null ? null : current(request.id(), request.version());
        return writeDraft(existing, request.number(), request.name(), planning.lock(request.rule(), List.of()));
    }

    /** 方案已一次锁定全部规则和真实单据。同一事务直接发布刚写入的草稿，避免重复加载两端描述。 */
    int install(BillConversionEntity existing, String number, String name, ConversionSnapshot snapshot) {
        var saved = writeDraft(existing, number, name, snapshot);
        return release(saved, snapshot).getPublishedVersion();
    }

    private BillConversionEntity writeDraft(BillConversionEntity existing, String number, String name, ConversionSnapshot snapshot) {
        var model = snapshot.rule();
        String draft = validateDraft(snapshot);
        var entity = existing == null ? new BillConversionEntity() : existing;
        if (existing == null) {
            entity.setVersion(0);
            entity.setPublishedVersion(0);
            entity.setCreateUser(user.getUserId());
            entity.setNumber(number);
            entity.setSourceKey(model.source().objectKey());
            entity.setTargetKey(model.target().objectKey());
        } else {
            check(entity.getNumber().equals(number) && entity.getSourceKey().equals(model.source().objectKey()) && entity.getTargetKey().equals(model.target().objectKey()), "已保存的规则不能修改编码、源对象或目标对象");
        }
        entity.setName(name.strip());
        entity.setUpdateUser(user.getUserId());
        entity.setDraft(draft);
        entity.setSourceVersion(model.source().version());
        entity.setTargetVersion(model.target().version());
        entity.setChanged(true);
        if (entity.getPublishedVersion() > 0) {
            var released = mapper.publication(number);
            // 旧版快照可能省略新增字段的默认值。与发布、升级使用相同的强类型相等判断，恢复时沿用原快照正文。
            if (released != null && released.publishedVersion() == entity.getPublishedVersion() && entity.getName().equals(released.name())
                    && released.definition() != null && (draft.equals(released.definition()) || snapshot.equals(json.readValue(released.definition(), ConversionSnapshot.class)))) {
                entity.setDraft(released.definition());
                entity.setChanged(false);
            }
        }
        if (existing == null) {
            try {
                mapper.insert(entity);
            } catch (DuplicateKeyException exception) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "规则编码已存在", exception);
            }
        } else {
            conflict(mapper.updateById(entity) != 1);
        }
        return entity;
    }

    BillConversionEntity publish(BillConversionEntity entity) {
        var saved = json.readValue(entity.getDraft(), ConversionSnapshot.class);
        var snapshot = planning.lock(saved.rule(), List.of());
        conflict(!snapshot.equals(saved));
        return release(entity, snapshot);
    }

    private BillConversionEntity release(BillConversionEntity entity, ConversionSnapshot snapshot) {
        validatePublication(snapshot);
        if (entity.getChanged()) {
            entity.setUpdateUser(user.getUserId());
            entity.setPublishedVersion(entity.getPublishedVersion() + 1);
            entity.setChanged(false);
            mapper.release(IdWorker.getId(), entity, user.getUserId());
            conflict(mapper.updateById(entity) != 1);
        }
        return entity;
    }

    void validatePublication(ConversionSnapshot snapshot) {
        var issues = new ArrayList<ConversionIssueVO>();
        planning.compile(snapshot, List.of(), issues);
        if (!issues.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, issues.getFirst().message());
        }
    }

    BillConversionEntity current(Long id, Integer version) {
        check(id != null && version != null, "请选择已保存的规则和版本");
        var entity = mapper.lock(id);
        conflict(entity == null || !version.equals(entity.getVersion()));
        return entity;
    }

    private static void conflict(boolean changed) {
        if (changed) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "规则、组织、单据或引用数据已变化，请刷新后重试");
        }
    }
}
