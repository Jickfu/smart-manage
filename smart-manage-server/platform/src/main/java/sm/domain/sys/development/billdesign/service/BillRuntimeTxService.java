package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.billdesign.model.form.BillCommandForm;
import sm.domain.sys.development.billdesign.model.form.BillListForm;
import sm.domain.sys.development.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.development.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.development.billdesign.model.vo.BillRuntimeVO;
import sm.system.response.PageData;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class BillRuntimeTxService {
    private final BillRuntimeReader reader;
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final BillReferences references;
    private final BillRuntimeWriter writer;

    public BillRuntimeVO definition(BillCommandForm form) {
        var access = reader.access(form.objectKey(), null, "listPage");
        return new BillRuntimeVO(access.version(), access.orgId(), BillPageProjection.page(access.model()), access.permissions());
    }

    public PageData<BillRecordVO> listPage(BillListForm form) {
        var access = reader.request(form.getObjectKey(), form.getPublishedVersion(), "listPage");
        var page = tables.listPage(access.model(), access.orgId(), access.userId(), form);
        return PageData.of(page.getTotal(), page.getPageNum(), page.getPageSize(), references.decorate(access.model(), page.getRecords(), access.orgId()));
    }

    public BillRecordVO detail(BillCommandForm form) {
        check(form.id() != null, "缺少单据标识");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "detail");
        var record = tables.detail(access.model(), access.orgId(), access.userId(), form.id());
        return references.decorate(access.model(), List.of(record), access.orgId()).getFirst();
    }

    public PageData<BillReferenceVO> referenceOptions(BillReferenceForm form) {
        var access = reader.request(form.getObjectKey(), form.getPublishedVersion(), "LIST".equals(form.getScope()) ? "listPage" : "save");
        return references.options(access.model(), form, access.orgId(), access.userId());
    }

    public String write(BillSaveForm form, boolean submit) {
        var access = reader.request(form.objectKey(), form.publishedVersion(), submit ? "submit" : "save");
        return Long.toString(writer.write(access, form, submit));
    }

    public String delete(BillCommandForm form) {
        check(form.id() != null && form.version() != null, "请提供单据标识与版本");
        var access = reader.request(form.objectKey(), form.publishedVersion(), "delete");
        var model = access.model();
        plugins.validate(model);
        var previous = tables.delete(model, access.orgId(), access.userId(), form.id(), form.version(),
                values -> plugins.invoke(model, access.version(), "delete.validate", form.id(), access.orgId(), access.userId(), values));
        plugins.invoke(model, access.version(), "delete.afterWrite", form.id(), access.orgId(), access.userId(), previous);
        return form.id().toString();
    }
}
