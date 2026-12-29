package sm.domain.sys.development.billdesign.service;

import java.util.HashMap;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillSaveForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 页面和业务对象契约共用整单写入流程。调用方在当前事务中锁定发布版本并核验操作权限。 */
@Component
@RequiredArgsConstructor
class BillRuntimeWriter {
    private final BillTableStore tables;
    private final BillPlugins plugins;
    private final BillReferences references;

    long write(BillRuntimeReader.Access access, BillSaveForm form, boolean submit) {
        check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开单据");
        String operation = submit ? "submit" : "save";
        var model = access.model();
        if (form.id() != null) {
            tables.requireEditable(model, access.orgId(), access.userId(), form.id(), form.version());
        }
        var previous = form.id() == null ? null : tables.detail(model, access.orgId(), access.userId(), form.id());
        form = BillValues.prepare(model, form, submit, access.userId(), previous, references);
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
        return id;
    }
}
