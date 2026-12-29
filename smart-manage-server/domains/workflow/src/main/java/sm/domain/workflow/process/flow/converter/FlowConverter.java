package sm.domain.workflow.process.flow.converter;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.EventEntity;
import sm.domain.workflow.process.flow.model.entity.InstanceEntity;
import sm.domain.workflow.process.flow.model.entity.NoticeEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.entity.TaskEntity;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO.BindingDefinitionVO;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO.BindingOrganizationVO;
import sm.domain.workflow.process.flow.model.vo.BindingVO;
import sm.domain.workflow.process.flow.model.vo.DesignVO;
import sm.domain.workflow.process.flow.model.vo.EventVO;
import sm.domain.workflow.process.flow.model.vo.InstanceDetailVO;
import sm.domain.workflow.process.flow.model.vo.InstanceVO;
import sm.domain.workflow.process.flow.model.vo.NoticeVO;
import sm.domain.workflow.process.flow.model.vo.TaskVO;
import sm.infrastructure.mapping.SmMapperConfig;

@Mapper(config = SmMapperConfig.class)
public interface FlowConverter {
    @Mapping(target = "currentNumber", ignore = true)
    NoticeVO toNotice(NoticeEntity entity);

    @Mapping(target = "createUserName", ignore = true)
    @Mapping(target = "updateUserName", ignore = true)
    @Mapping(target = "creatorId", source = "createUser")
    @Mapping(target = "automationAuthorized", ignore = true)
    @Mapping(target = "boundBusiness", ignore = true)
    DesignVO toDesign(DesignEntity entity);

    @Mapping(target = "createUserName", ignore = true)
    @Mapping(target = "updateUserName", ignore = true)
    @Mapping(target = "automationAuthorized", ignore = true)
    BindingVO toBinding(BindingEntity entity);

    @Mapping(target = "definition", source = "entity")
    @Mapping(target = "org", source = "entity")
    @Mapping(target = "boundBusiness", ignore = true)
    @Mapping(target = "automationAuthorized", ignore = true)
    BindingDetailVO toBindingDetail(BindingEntity entity);

    // 编辑方案回显绑定版本的快照，不能跟随最新草稿改名。
    @Mapping(target = "id", source = "definitionId")
    @Mapping(target = "name", source = "definitionName")
    BindingDefinitionVO toBindingDefinition(BindingEntity entity);

    default BindingOrganizationVO toBindingOrganization(BindingEntity entity) {
        // 全部组织的显示名称只用于列表，编辑时不能构造一个没有 ID 的已选组织。
        return entity.getOrgId() == null ? null : new BindingOrganizationVO(entity.getOrgId(), entity.getOrgName());
    }

    @Mapping(target = "currentNumber", ignore = true)
    InstanceVO toInstance(InstanceEntity entity);

    @Mapping(target = "currentNumber", ignore = true)
    TaskVO toTask(TaskEntity entity);

    @Mapping(target = "currentNumber", ignore = true)
    EventVO toEvent(EventEntity entity);

    @Mapping(target = "createUserName", ignore = true)
    @Mapping(target = "updateUserName", ignore = true)
    @Mapping(target = "createTime", ignore = true)
    @Mapping(target = "version", source = "version")
    @Mapping(target = "boundBusiness", ignore = true)
    DesignVO toPublished(ReleaseEntity release);

    @Mapping(target = "currentNumber", ignore = true)
    @Mapping(target = "model", ignore = true)
    @Mapping(target = "logs", ignore = true)
    @Mapping(target = "tasks", ignore = true)
    @Mapping(target = "myTaskId", ignore = true)
    @Mapping(target = "canWithdraw", ignore = true)
    @Mapping(target = "bindingRevision", ignore = true)
    @Mapping(target = "approvalViewKey", ignore = true)
    InstanceDetailVO toDetail(InstanceEntity entity);
}
