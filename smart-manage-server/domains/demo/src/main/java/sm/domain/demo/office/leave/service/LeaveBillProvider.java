package sm.domain.demo.office.leave.service;

import org.springframework.stereotype.Component;

import sm.domain.demo.office.leave.model.entity.LeaveEntity;
import sm.domain.sys.base.billdesign.contract.CodeBillProvider;

/** 仅登记带注解的业务字段，请假仍经原服务授权及读写。 */
@Component
class LeaveBillProvider implements CodeBillProvider {
    @Override
    public Class<?> type() {
        return LeaveEntity.class;
    }
}
