package sm.domain.sys.development.billdesign.service;

import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.form.BillHistoryForm;
import sm.domain.sys.development.billdesign.model.vo.BillDesignVO;
import sm.domain.sys.development.billdesign.model.vo.BillHistoryVO;
import sm.system.aop.log.BizLog;
import sm.system.security.authorization.AdministratorOnly;

@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillHistoryService {
    private final BillHistoryStore store;
    private final BillHistoryTxService tx;
    private final BillDesignService designs;
    private final BillPhysicalComparison physical;
    private final BillDefinitionCodec codec;
    private final JsonMapper json;

    public BillHistoryVO history(String objectKey) {
        return store.history(objectKey);
    }

    public BillHistoryVO.Preview preview(BillHistoryForm.Preview request) {
        var design = store.design(request.objectKey());
        var incoming = store.snapshot(design, request.sourceVersion());
        var merge = new BillHistoryMerge(json, List.of());
        boolean current = design.getPublishedVersion().equals(request.sourceVersion());
        var installed = current ? incoming : store.snapshot(design, design.getPublishedVersion());
        if (!current) {
            merge.compare(installed, codec.read(design.getDraft()), incoming);
        }
        return new BillHistoryVO.Preview(design.getVersion(), design.getPublishedVersion(), incoming, merge.changes(), physical.compare(installed, incoming));
    }

    /** 工作台只传所选版本；现场比对始终采用该对象的当前正式版，不把所选历史基线视为表的所有者。 */
    public List<BillHistoryVO.Physical> physical(String objectKey, int draftVersion, Integer targetVersion) {
        var design = store.design(objectKey);
        BillChecks.current(design.getVersion() == draftVersion);
        var installed = design.getPublishedVersion() == 0 ? null : store.snapshot(design, design.getPublishedVersion());
        var target = targetVersion == null
                ? codec.read(design.getDraft())
                : targetVersion.equals(design.getPublishedVersion()) ? installed : store.snapshot(design, targetVersion);
        return physical.compare(installed, target);
    }

    public BillDesignVO candidate(BillHistoryForm request) {
        var candidate = tx.candidate(request);
        var detail = designs.assemble(candidate.design(), true);
        return new BillDesignVO(detail.objectKey(), candidate.merged().name(), detail.version(), detail.publishedVersion(),
                candidate.merged(), detail.installed(), detail.fills(), BillDefinitionCodec.version(candidate.merged()));
    }

    @BizLog(value = "合入历史设计显示属性", recordRequest = false, recordResponse = false)
    public BillDesignVO restore(BillHistoryForm request) {
        return designs.assemble(tx.restore(request), true);
    }
}
