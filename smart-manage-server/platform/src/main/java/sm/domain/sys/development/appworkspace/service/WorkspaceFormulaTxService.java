package sm.domain.sys.development.appworkspace.service;

import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appworkspace.mapper.WorkspaceFormulaMapper;
import sm.domain.sys.development.appworkspace.model.entity.WorkspaceFormulaEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 发布只允许切换通过试算的同一份草稿。试算在事务外进行，持久化按版本复核。 */
@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class WorkspaceFormulaTxService {
    private final WorkspaceFormulaMapper mapper;
    private final CurrentUserContext user;

    public WorkspaceFormulaEntity save(WorkspaceFormulaEntity command) {
        boolean fresh = command.getId() == null;
        if (fresh) {
            check(command.getVersion() == null && command.getRevision() == mapper.latest(command.getNumber()) + 1);
            command.setVersion(0);
            command.setCreateUser(user.getUserId());
        } else {
            var saved = draft(command.getId(), command.getVersion());
            check(saved.getRevision().equals(command.getRevision()) && saved.getNumber().equals(command.getNumber()));
        }
        command.setUpdateUser(user.getUserId());
        command.setReleased(false);
        try {
            check((fresh ? mapper.insert(command) : mapper.updateById(command)) == 1);
        } catch (DuplicateKeyException failure) {
            throw new BizException(ResultEnum.UNIQUE_CONFLICT, "该函数编码已有新版本或未发布的草稿", failure);
        }
        return command;
    }

    public WorkspaceFormulaEntity publish(Long id, Integer version, String definition) {
        var entity = draft(id, version);
        entity.setDefinition(definition);
        entity.setReleased(true);
        entity.setUpdateUser(user.getUserId());
        check(mapper.updateById(entity) == 1);
        return entity;
    }

    private WorkspaceFormulaEntity draft(Long id, Integer version) {
        var entity = mapper.selectById(id);
        check(entity != null && !entity.getReleased() && Objects.equals(entity.getVersion(), version));
        return entity;
    }

    private static void check(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "公式草稿已变化，请刷新后重新核对");
        }
    }
}
