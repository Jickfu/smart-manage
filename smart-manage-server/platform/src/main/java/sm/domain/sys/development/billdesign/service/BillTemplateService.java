package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillTemplateForms;
import sm.domain.sys.development.billdesign.model.vo.BillTemplateVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillTemplateService {
    private final BillTemplateStore store;
    private final BillDesignMapper designs;
    private final BillTemplateTxService tx;

    public List<BillTemplateVO> list() {
        return store.list();
    }

    public List<BillTemplateVO.Option> sources() {
        return designs.deliveryOptions().stream().map(option -> new BillTemplateVO.Option(option.objectKey(), option.name(), option.objectKind(), option.version())).toList();
    }

    public BillTemplateVO.Preview preview(BillTemplateForms.Source source) {
        return tx.preview(source);
    }

    @BizLog(value = "发布业务模板", recordRequest = false, recordResponse = false)
    public void publish(BillTemplateForms.Publish form) {
        tx.publish(form);
    }

    @BizLog(value = "调整业务模板启停状态", recordResponse = false)
    public void status(BillTemplateForms.Status form) {
        tx.status(form);
    }

    @BizLog(value = "复制业务对象", recordRequest = false, recordResponse = false)
    public void copy(BillTemplateForms.Copy form) {
        tx.copy(form);
    }

    public BillTemplateVO.Review review(BillTemplateForms.Update form) {
        return tx.update(form, false);
    }

    @BizLog(value = "合入业务模板更新", recordRequest = false, recordResponse = false)
    public void apply(BillTemplateForms.Update form) {
        tx.update(form, true);
    }
}
