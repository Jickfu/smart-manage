package sm.domain.sys.development.billdesign.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillHistoryForm;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillHistoryTxService {
    private final BillDesignWriter writer;
    private final BillHistoryStore store;
    private final BillDefinitionCodec codec;
    private final JsonMapper json;

    record Candidate(BillDesignEntity design, BillDefinitionForm merged) {
    }

    public Candidate candidate(BillHistoryForm request) {
        var design = store.design(request.objectKey());
        // 查询实体可能仍在当前事务的 MyBatis 一级缓存中，预览只返回独立候选，不修改实体。
        return new Candidate(design, merge(design, request));
    }

    public BillDesignEntity restore(BillHistoryForm request) {
        var design = writer.lock(request.objectKey());
        var merged = merge(design, request);
        // 与正常保存共用设计锁、业务校验和修订号，不触碰模板采用基线、方案归属或待执行的回填声明。
        var saved = writer.save(merged, design, null);
        store.record(saved, request);
        return saved;
    }

    private BillDefinitionForm merge(BillDesignEntity design, BillHistoryForm request) {
        current(design != null && design.getVersion().equals(request.version()) && design.getPublishedVersion().equals(request.publishedVersion()));
        check(request.sourceVersion() != null && request.sourceVersion() < design.getPublishedVersion(), "只能采用早于当前正式版的历史版本");
        check(request.paths() != null && !request.paths().isEmpty(), "请选择要采用的显示属性");
        var base = store.snapshot(design, design.getPublishedVersion());
        var incoming = store.snapshot(design, request.sourceVersion());
        var merged = new BillHistoryMerge(json, request.paths()).compare(base, codec.read(design.getDraft()), incoming);
        BillChecks.draft(merged);
        return merged;
    }
}
