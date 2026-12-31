package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;

import static sm.domain.sys.development.billdesign.service.BillChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillDesignTxService {
    private final SolutionOwnership ownership;
    private final WorkspaceGrouping grouping;
    private final BillCatalogWriter catalog;
    private final BillDesignWriter writer;
    private final BillDefinitionCodec codec;

    public List<BillCatalogVO.App> apps() {
        return catalog.apps();
    }

    public BillDesignEntity save(BillDesignForm request) {
        var model = request.definition();
        BillChecks.draft(model);
        var entity = writer.lock(model.objectKey());
        current(entity == null ? request.version() == null : entity.getVersion().equals(request.version()));
        var saved = writer.save(model, entity);
        if (request.workspaceGroupId() != null) {
            BillChecks.check(entity == null, "已保存单据请从应用开发调整分组");
            String key = saved.getObjectKey();
            grouping.assign(key.substring(0, key.lastIndexOf('.')), "BILL", saved.getId().toString(), request.workspaceGroupId());
        }
        return saved;
    }

    private BillDesignWriter.Publication prepare(BillDesignForm request) {
        var entity = writer.lock(request.objectKey());
        current(entity != null && entity.getVersion().equals(request.version()));
        ownership.requireLocalPublication("BILL", entity.getObjectKey());
        return writer.prepare(entity, codec.read(entity.getDraft()), Map.of(), true);
    }

    public List<String> plan(BillDesignForm request) {
        return writer.steps(prepare(request));
    }

    public BillDesignEntity publish(BillDesignForm request) {
        return writer.publish(prepare(request));
    }
}
