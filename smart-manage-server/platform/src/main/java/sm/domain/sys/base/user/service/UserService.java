package sm.domain.sys.base.user.service;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.alicp.jetcache.anno.CacheInvalidate;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.attachment.service.AttachmentService;
import sm.domain.sys.base.common.constant.BaseCacheName;
import sm.domain.sys.base.common.helper.UserCacheInvalidator;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.converter.UserConverter;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserListForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.UserAssignmentVO;
import sm.domain.sys.base.user.model.vo.UserCreateNewDataVO;
import sm.domain.sys.base.user.model.vo.UserDetailVO;
import sm.domain.sys.base.user.model.vo.UserListVO;
import sm.system.aop.log.BizLog;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;

/**
 * 用户基础资料管理服务：负责 CRUD、启停状态和管理员维护流程。
 *
 * @author Chekfu
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class UserService {
    private final UserMapper mapper;
    private final UserAssignmentLoader assignmentLoader;
    private final OrgReferenceReader orgReferenceReader;
    private final AttachmentService attachmentService;
    private final UserTxService txService;
    private final UserCacheInvalidator userCacheInvalidator;
    private final UserConverter converter;

    public PageData<UserListVO> listPage(UserListForm form) {
        UserListQuery query = UserListQuery.from(form, orgReferenceReader);
        Page<UserEntity> page = new Page<>(form.getPageNum(), form.getPageSize());
        Page<UserEntity> result = mapper.selectScopedPage(page, query.keyword(), query.orgIds(),
                query.unassigned(), null, query.conditions());
        var vos = result.getRecords().stream().map(converter::toListVO).collect(Collectors.toList());
        for (UserListVO vo : vos) {
            vo.setAvatar(avatarUrl(vo.getId(), vo.getAvatarAttachmentId()));
        }
        assembleAssignments(vos, result.getRecords().stream().map(UserEntity::getId).toList(), query.orgIds());
        return PageData.of(result.getTotal(), form.getPageNum(), form.getPageSize(), vos);
    }

    @BizLog("保存用户")
    @CacheInvalidate(name = BaseCacheName.USER_INFO, key = "#form.id", condition = "#form.id != null")
    public Long save(UserSaveForm form) {
        UserEntity previous = form.getId() == null ? null : mapper.selectById(form.getId());
        UserLifecyclePolicy.checkSave(form, previous);
        Long userId = previous == null ? IdWorker.getId() : previous.getId();
        // 确认失败会回滚到临时状态，保留上传供重试，不能按未经确认的 ID 补偿删除。
        Long savedId = txService.save(form, userId);
        deleteReplacedAvatar(
                previous == null ? null : previous.getAvatarAttachmentId(), form.getAvatarAttachmentId());
        if (form.getAssignments().isEmpty()) {
            userCacheInvalidator.tryRefreshUsers(List.of(savedId));
        }
        return savedId;
    }

    @BizLog("删除用户")
    @CacheInvalidate(name = BaseCacheName.USER_INFO, key = "#id")
    public void deleteById(Long id) {
        UserLifecyclePolicy.checkTarget(mapper.selectById(id));
        txService.deleteById(id);
        userCacheInvalidator.tryRefreshUsers(List.of(id));
    }

    @BizLog("启用用户")
    public void enable(List<Long> ids) {
        checkLifecycleTargets(ids);
        txService.updateEnabled(ids, true);
        userCacheInvalidator.tryRefreshUsers(ids);
    }

    @BizLog("禁用用户")
    public void disable(List<Long> ids) {
        checkLifecycleTargets(ids);
        txService.updateEnabled(ids, false);
        userCacheInvalidator.tryRefreshUsers(ids);
    }

    /** 批量命令在任何写入之前检查全部目标，混入管理员时整体拒绝。 */
    private void checkLifecycleTargets(List<Long> ids) {
        for (UserEntity target : mapper.selectByIds(ids)) {
            UserLifecyclePolicy.checkTarget(target);
        }
    }

    /** 查询用户基础详情和全部任职；角色关系必须通过带组织上下文的独立查询获取。 */
    public UserDetailVO detail(Long id) {
        UserEntity userEntity = mapper.selectById(id);
        if (userEntity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        UserDetailVO userInfoVO = converter.toDetailVO(userEntity);
        userInfoVO.setAvatar(avatarUrl(id, userEntity.getAvatarAttachmentId()));
        userInfoVO.setAssignments(assignmentLoader.findByUserId(id));
        return userInfoVO;
    }

    private void assembleAssignments(List<UserListVO> users, List<Long> userIds, List<Long> scopedOrgIds) {
        Map<Long, List<UserAssignmentVO>> assignmentByUser = assignmentLoader.findByUserIds(userIds, scopedOrgIds);
        for (UserListVO user : users) {
            user.setAssignments(assignmentByUser.getOrDefault(user.getId(), List.of()));
        }
    }

    private String avatarUrl(Long userId, Long attachmentId) {
        return attachmentId == null ? null : "/sys/base/user/avatar/" + userId + "?v=" + attachmentId;
    }

    private void deleteReplacedAvatar(Long previousAvatarAttachmentId, Long nextAvatarId) {
        if (previousAvatarAttachmentId == null || previousAvatarAttachmentId.equals(nextAvatarId)) {
            return;
        }
        deleteDetachedAvatar(previousAvatarAttachmentId);
    }

    private void deleteDetachedAvatar(Long attachmentId) {
        if (attachmentId == null) {
            return;
        }
        try {
            attachmentService.deleteForAggregate(attachmentId);
        } catch (IOException | RuntimeException exception) {
            log.warn("用户头像清理失败，需按附件ID重试: id={}", attachmentId, exception);
        }
    }

    /**
     * 获取用户新增默认值
     */
    public UserCreateNewDataVO createNewData() {
        UserCreateNewDataVO vo = new UserCreateNewDataVO();
        // 普通用户可在无组织的情况下使用个人功能。
        vo.setEnabled(true);
        // 可根据业务需要设置默认角色等
        return vo;
    }
}
