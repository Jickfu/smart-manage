package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Map;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.billdesign.contract.BillEvolution;
import sm.domain.sys.development.billdesign.contract.BillPublicationImpact;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.entity.BillDesignEntity;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.vo.BillCatalogVO;
import sm.domain.sys.development.common.PublicationLimits;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;
import static sm.domain.sys.development.billdesign.service.BillChecks.current;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillDesignTxService {
    private final SolutionOwnership ownership;
    private final BillCatalogWriter catalog;
    private final BillDesignWriter writer;
    private final BillDefinitionCodec codec;
    private final BillEvolutionStore store;
    private final BillDesignMapper mapper;
    private final JdbcTemplate jdbc;
    private final List<BillPublicationImpact> impacts;

    public List<BillCatalogVO.App> apps() {
        return catalog.apps();
    }

    public BillDesignEntity save(BillDesignForm request) {
        var model = request.definition();
        BillChecks.draft(model);
        var entity = writer.lock(model.objectKey());
        current(entity == null ? request.version() == null : entity.getVersion().equals(request.version()));
        // 版本锁防止并发覆盖，格式能力防止旧页面读到新稿后丢失未识别的过滤与联动设置。
        int supported = request.supportedSchemaVersion() == null ? 7 : request.supportedSchemaVersion();
        BillChecks.check(BillDefinitionCodec.version(model) <= supported
                && (entity == null || BillDefinitionCodec.version(codec.read(entity.getDraft())) <= supported), "当前编辑器无法完整保存此设计，请刷新页面");
        var saved = writer.save(model, entity, request.workspaceGroupId());
        store.save(saved, request.fills());
        return saved;
    }

    private BillDesignWriter.Publication prepare(BillDesignForm request, Attempt attempt) {
        boolean execute = attempt != null;
        var entity = execute ? writer.lock(request.objectKey()) : mapper.find(request.objectKey());
        // 请求锁和对象锁均已取得。此后即使修订或托管状态已变，也能给原请求明确的未执行回执。
        if (execute && entity != null) {
            attempt.previous = entity.getPublishedVersion();
            attempt.started = request.requestId() != null;
        }
        current(entity != null && entity.getVersion().equals(request.version()));
        ownership.requireLocalPublication("BILL", entity.getObjectKey());
        return writer.prepare(entity, codec.read(entity.getDraft()), Map.of(), execute);
    }

    private BillEvolutionPlanner.Plan inspect(BillDesignWriter.Publication publication, boolean execute) {
        var dependencies = publication.previousVersion() > 0 && publication.nextVersion() != publication.previousVersion()
                ? impacts.stream().flatMap(impact -> impact.issues(publication.next().objectKey()).stream()).toList()
                : List.<String>of();
        return writer.evolution(publication, null, dependencies, execute);
    }

    public BillEvolution evolution(BillDesignForm request) {
        PublicationLimits.limitLockWait(jdbc);
        return inspect(prepare(request, null), false).summary();
    }

    public List<String> plan(BillDesignForm request) {
        var result = evolution(request);
        check(result.issues().isEmpty(), String.join("；", result.issues()));
        return result.changes();
    }

    static final class Attempt {
        boolean started;
        boolean writing;
        int previous;
        BillEvolution overview;
    }

    public BillDesignEntity publish(BillDesignForm request, Attempt attempt) {
        if (request.requestId() != null) {
            var receipt = store.receipt(request, true);
            if (receipt != null) {
                check("COMMITTED".equals(receipt.status()), receipt.message());
                // 请求已成功时不再向现行草稿写入。后续编辑不能被一次迟到的重试覆盖。
                return writer.lock(request.objectKey());
            }
        }
        PublicationLimits.limitLockWait(jdbc);
        var publication = prepare(request, attempt);
        var plan = inspect(publication, true);
        var summary = plan.summary();
        attempt.overview = summary;
        check(summary.issues().isEmpty(), String.join("；", summary.issues()));
        check(!summary.requiresConfirmation() || attempt.started, "结构更名、必填与回填须预检后确认");
        check(request.fingerprint() == null || request.fingerprint().equals(summary.fingerprint()), "预检后定义、权限或存量数据发生变化，请重新预检");
        attempt.writing = true;
        var saved = writer.publish(publication, plan);
        if (attempt.started) {
            store.record(request, attempt.previous, saved.getPublishedVersion(), "COMMITTED", "单据定义和结构已确认", summary);
        }
        return saved;
    }

    public void failure(BillDesignForm request, Attempt attempt, String message) {
        if (store.receipt(request, true) == null) {
            store.record(request, attempt.previous, attempt.previous, attempt.writing ? "ROLLED_BACK" : "REJECTED", message, attempt.overview);
        }
    }
}
