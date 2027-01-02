package sm.domain.demo.procurement.purchaserequisition.service;

import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import sm.domain.demo.DemoSolutionFixture;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionEntryMapper;
import sm.domain.demo.procurement.purchaserequisition.mapper.PurchaseRequisitionMapper;

/** 采购样板在同一事务中使用真实的代码单据提供方与应用方案服务。 */
abstract class PurchaseConversionFixture extends DemoSolutionFixture {
    @Override
    protected void registerProviders() {
        super.registerProviders();
        session.getConfiguration().addMapper(PurchaseRequisitionMapper.class);
        session.getConfiguration().addMapper(PurchaseRequisitionEntryMapper.class);
        context.registerBean(PurchaseRequisitionMapper.class, () -> session.getMapper(PurchaseRequisitionMapper.class));
        context.registerBean(PurchaseRequisitionEntryMapper.class, () -> session.getMapper(PurchaseRequisitionEntryMapper.class));
        context.registerBean(PurchaseRequisitionDataScope.class, () -> new PurchaseRequisitionDataScope((resource, action) -> dataScope(1L, 1L, resource, action)));
        context.register(LocalValidatorFactoryBean.class, PurchaseRequisitionNumberReferenceProvider.class, PurchaseRequisitionWriter.class, PurchaseRequisitionTxService.class,
                PurchaseRequisitionResourceRegistration.class, PurchaseRequisitionBillProvider.class);
    }
}
