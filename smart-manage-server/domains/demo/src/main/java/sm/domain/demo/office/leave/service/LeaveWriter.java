package sm.domain.demo.office.leave.service;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.demo.common.BillNumber;
import sm.domain.demo.office.leave.constant.LeavePermission;
import sm.domain.demo.office.leave.mapper.LeaveAttachmentEntryMapper;
import sm.domain.demo.office.leave.mapper.LeaveMapper;
import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.demo.office.leave.model.form.LeaveSaveForm;
import sm.domain.sys.base.numberrule.contract.NumberGenerator;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.system.bill.BillStatusPolicy;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 原生请假命令和跨单建草稿共享同一写入规则。事务和聚合附件操作由发起命令的事务服务负责。 */
@Component
@RequiredArgsConstructor
class LeaveWriter {
    private static final BillStatusPolicy BILL_STATUS_POLICY = BillStatusPolicy.standard();
    private final LeaveMapper mapper;
    private final LeaveAttachmentEntryMapper entries;
    private final LeaveDataScope dataScope;
    private final CurrentUserContext currentUser;
    private final NumberGenerator numbers;

    record SavedLeave(LeaveEntity entity, Set<Long> attachmentIds, boolean attachmentsChanged) {
    }

    /** 新单的准备阶段只规范字段、核验组织和数据权限，不访问编号、附件或持久化入口。 */
    LeaveEntity prepare(LeaveSaveForm form, String action) {
        if (!form.getEndTime().isAfter(form.getStartTime())) {
            throw new BizException(ResultEnum.PARAM_ERROR, "结束时间必须晚于开始时间");
        }
        LeaveEntity entity;
        if (form.getId() == null) {
            entity = new LeaveEntity();
            entity.setClientKey(form.getClientKey());
            Long orgId = currentUser.getOrgId();
            if (!orgId.equals(form.getExpectedOrgId())) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "当前组织已变化，请切回原组织或刷新后重新创建");
            }
            entity.setOrgId(orgId);
            entity.setApplicantId(currentUser.getUserId());
            entity.setBillStatus(BILL_STATUS_POLICY.initialStatus());
            entity.setVersion(0);
            dataScope.requireAllowed(entity, action);
        } else {
            entity = lockOwned(form.getId(), form.getVersion(), action);
            BILL_STATUS_POLICY.requireEditable(entity.getBillStatus());
            if (!Objects.equals(entity.getClientKey(), form.getClientKey())) {
                throw new BizException(ResultEnum.PARAM_ERROR, "单据编辑标识不匹配");
            }
        }
        entity.setBizDate(form.getBizDate());
        entity.setLeaveType(form.getLeaveType());
        entity.setStartTime(form.getStartTime());
        entity.setEndTime(form.getEndTime());
        entity.setDays(form.getDays());
        entity.setReason(form.getReason().trim());
        return entity;
    }

    SavedLeave saveAggregate(LeaveSaveForm form, String action) {
        var entity = prepare(form, action);
        // 锁定主单后核对本轮选材。省略附件沿用原选择，提交权限只允许原样送审。
        Set<Long> current = form.getId() == null ? Set.of() : entries.selectAttachmentIds(entity.getId());
        Set<Long> selected = form.getAttachmentIds() == null ? current : new LinkedHashSet<>(form.getAttachmentIds());
        boolean changed = !selected.equals(current);
        if (changed && "SUBMIT".equals(action)) {
            StpUtil.checkPermission(LeavePermission.SAVE);
            dataScope.requireAllowed(entity, "SAVE");
        }
        if (form.getId() == null) {
            entity.setNumber(BillNumber.nextAvailable(numbers, LeaveNumberReferenceProvider.REFERENCE,
                    NumberGenerationContext.forOrganization(entity.getOrgId(), form.getBizDate()),
                    candidate -> mapper.exists(new LambdaQueryWrapper<LeaveEntity>()
                            .eq(LeaveEntity::getOrgId, entity.getOrgId())
                            .eq(LeaveEntity::getNumber, candidate))));
        }
        int affected = form.getId() == null ? mapper.insert(entity) : mapper.updateById(entity);
        if (affected != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假数据已变化");
        }
        return new SavedLeave(entity, selected, changed);
    }

    LeaveEntity lockOwned(Long id, Integer version, String action) {
        var entity = mapper.selectOne(new LambdaQueryWrapper<LeaveEntity>().eq(LeaveEntity::getId, id).last("FOR UPDATE"));
        if (entity == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "请假申请不存在");
        }
        // 先按加锁后的归属复核范围，不能通过版本或状态差异探知范围外单据。
        requireOwned(entity, action);
        if (!Objects.equals(entity.getVersion(), version)) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "请假申请已变化，请刷新");
        }
        return entity;
    }

    void requireOwned(LeaveEntity entity, String action) {
        dataScope.requireAllowed(entity, action);
        if (!Objects.equals(entity.getApplicantId(), currentUser.getUserId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "只能修改本人的请假申请");
        }
    }
}
