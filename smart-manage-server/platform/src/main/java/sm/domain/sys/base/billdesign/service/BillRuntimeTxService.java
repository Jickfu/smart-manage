package sm.domain.sys.base.billdesign.service;

import java.util.HashMap;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.base.billdesign.model.form.BillCommandForm;
import sm.domain.sys.base.billdesign.model.form.BillListForm;
import sm.domain.sys.base.billdesign.model.form.BillReferenceForm;
import sm.domain.sys.base.billdesign.model.form.BillSaveForm;
import sm.domain.sys.base.billdesign.model.vo.BillRecordVO;
import sm.domain.sys.base.billdesign.model.vo.BillReferenceVO;
import sm.domain.sys.base.billdesign.model.vo.BillRuntimeVO;
import sm.system.response.PageData;

import static sm.domain.sys.base.billdesign.service.BillChecks.check;

@Service
@Transactional(rollbackFor = Exception.class)
@RequiredArgsConstructor
class BillRuntimeTxService {
    private final BillRuntimeReader reader;
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final BillReferences references;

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
        String operation = submit ? "submit" : "save";
        var access = reader.request(form.objectKey(), form.publishedVersion(), operation);
        check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开单据");
        var model = access.model();
        if (form.id() != null) {
            tables.requireEditable(model, access.orgId(), access.userId(), form.id(), form.version());
        }
        var previous = form.id() == null ? null : tables.detail(model, access.orgId(), access.userId(), form.id());
        form = BillValues.prepare(model, form, submit, access.userId(), previous);
        plugins.validate(model);
        var values = new HashMap<>(form.values());
        plugins.invoke(model, access.version(), operation + ".beforeWrite", form.id(), access.orgId(), access.userId(), values);
        // 写前插件只能修改已经绑定的单头值，最终类型、必填和引用仍由平台检查。
        var command = new BillSaveForm(form.objectKey(), access.version(), access.orgId(), form.id(), form.version(), form.bizDate(), values, form.entries());
        BillValues.verify(model, command, submit);
        references.validate(model, command, access.orgId(), submit ? null : previous);
        plugins.invoke(model, access.version(), operation + ".validate", form.id(), access.orgId(), access.userId(), values);
        long id = tables.save(model, access.orgId(), access.userId(), command, submit);
        plugins.invoke(model, access.version(), operation + ".afterWrite", id, access.orgId(), access.userId(), values);
        return Long.toString(id);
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
