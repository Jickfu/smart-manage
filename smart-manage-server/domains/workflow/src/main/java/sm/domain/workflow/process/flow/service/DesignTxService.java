package sm.domain.workflow.process.flow.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.workflow.process.flow.converter.FlowConverter;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.DesignDeleteForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.domain.workflow.process.flow.model.form.ReleaseAuthorizationForm;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO;
import sm.domain.workflow.process.flow.model.vo.DesignVO;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class DesignTxService {
    private final SolutionOwnership ownership;
    private final WorkspaceGrouping grouping;
    private final DesignWriter writer;
    private final FlowConverter converter;
    private final BusinessDirectory businesses;
    private final FeaturePathReader features;

    DesignVO save(DesignForm form) {
        var design = writer.save(form);
        // 保存结果直接进入详情缓存，绑定字段在提交前一并装配。
        var view = converter.toDesign(design);
        view.setBoundBusiness(businesses.boundBusiness(design.getBusinessType(), features));
        if (form.getWorkspaceGroupId() != null) {
            FlowRules.check(form.getId() == null, "已保存流程请从应用开发调整分组");
            FlowRules.check(view.getBoundBusiness() != null, "当前流程所属功能不可用，请重新选择");
            String feature = view.getBoundBusiness().getFeatureKey();
            grouping.assign(feature.substring(0, feature.lastIndexOf('/')).replace('/', '.'), "FLOW", design.getId().toString(), form.getWorkspaceGroupId());
        }
        return view;
    }

    void delete(DesignDeleteForm form) {
        writer.delete(form);
        grouping.remove("FLOW", form.id().toString());
    }

    ReleaseEntity publish(PublishForm form) {
        var design = writer.preparePublication(form);
        ownership.requireLocalPublication("FLOW", design.getCode());
        return writer.publish(design);
    }

    void authorize(ReleaseAuthorizationForm form) {
        writer.authorize(form);
    }

    BindingDetailVO saveBinding(BindingForm form) {
        var saved = writer.saveBinding(form);
        var view = converter.toBindingDetail(saved.item());
        view.setAutomationAuthorized(saved.authorized());
        view.setBoundBusiness(businesses.boundBusiness(saved.item().getBusinessType(), features));
        return view;
    }

    void enable(BindingEnableForm form) {
        writer.enable(form);
    }
}
