package sm.domain.sys.development.billconversion.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Release;
import sm.domain.sys.development.billconversion.model.form.DrawOptionsForm;
import sm.domain.sys.development.billconversion.model.form.DrawSourcesForm;
import sm.domain.sys.development.billconversion.model.form.PushExecuteForm;
import sm.domain.sys.development.billconversion.model.form.PushOptionsForm;
import sm.domain.sys.development.billconversion.model.form.PushRelationsForm;
import sm.domain.sys.development.billconversion.model.vo.DrawOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushOptionVO;
import sm.domain.sys.development.billconversion.model.vo.PushReceiptVO;
import sm.domain.sys.development.billconversion.model.vo.PushRelationVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.system.bill.StandardBillStatus;
import sm.system.exception.BizException;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillPushTxService {
    private final CurrentUserContext user;
    private final BillPushMapper mapper;
    private final BillObjectGateway gateway;
    private final PushExecution execution;
    private final JsonMapper json;
    private final PushRelations relations;
    private final PushQuantities quantities;
    private final PushQuantityLedger ledger;

    record Input(ConversionSnapshot snapshot, BillDocument source, ConversionCompiler.Plan plan, PushReceiptVO replay, Map<String, Map<Long, BigDecimal>> quantities) {
    }

    private record DrawRoute(Release release, BillDescriptor source) {
    }

    public List<DrawOptionVO> drawOptions(DrawOptionsForm request) {
        organization(request.expectedOrgId());
        return drawRoutes(request.targetKey(), null, null).stream().map(route -> {
            var release = route.release();
            var source = route.source();
            var grouping = decode(release).rule().grouping();
            return new DrawOptionVO(release.ruleId(), release.publishedVersion(), release.name(), release.number(), source.objectKey(), source.name(), grouping != null, grouping != null && grouping.append());
        }).toList();
    }

    public PageData<BillPage.Item> drawSources(DrawSourcesForm request) {
        organization(request.getExpectedOrgId());
        check(request.getRuleId() > 0 && request.getPublishedVersion() > 0, "请选择已发布的选单规则");
        check(request.getFilters() == null && request.getSortField() == null && request.getSortOrder() == null, "选单只支持按完整源单编号查询");
        var routes = drawRoutes(request.getTargetKey(), request.getRuleId(), request.getPublishedVersion());
        current(routes.size() == 1);
        // 来源和版本只取已授权的发布快照。这里只按单头分页，选中后由 options 和 execute 核对条件、重复策略及反写权限。
        var source = routes.getFirst().source();
        var query = new BillQuery(request.getPageNum(), request.getPageSize(), request.getNumber());
        var page = gateway.query(source.objectKey(), source.version(), query);
        return PageData.of(page.total(), query.pageNum(), query.pageSize(), page.records());
    }

    private List<DrawRoute> drawRoutes(String targetKey, Long ruleId, Integer version) {
        check(targetKey != null && !targetKey.isBlank() && targetKey.length() <= 120, "请选择目标单据");
        var releases = mapper.drawCandidates(targetKey, ruleId, version);
        var target = gateway.currentDefinition(targetKey, Operation.CREATE_DRAFT);
        gateway.authorizedDefinition(targetKey, target.version(), Operation.READ);
        var routes = new ArrayList<DrawRoute>();
        // 同一来源可以有多条规则，当前请求内只核验一次该对象的读取权限和现行结构。
        var sources = new HashMap<String, Optional<BillDescriptor>>();
        for (var release : releases) {
            var snapshot = decode(release);
            if (!target.equals(snapshot.target())) {
                continue;
            }
            var source = snapshot.source();
            if (!source.equals(sources.computeIfAbsent(source.objectKey(), this::drawSource).orElse(null))) {
                continue;
            }
            try {
                execution.compile(snapshot);
                routes.add(new DrawRoute(release, source));
            } catch (BizException failure) {
                PushRelations.requireSkippable(failure);
            }
        }
        return routes;
    }

    private Optional<BillDescriptor> drawSource(String key) {
        try {
            return Optional.of(gateway.currentDefinition(key, Operation.READ));
        } catch (BizException failure) {
            PushRelations.requireSkippable(failure);
            return Optional.empty();
        }
    }

    public List<PushOptionVO> options(PushOptionsForm request) {
        organization(request.expectedOrgId());
        validate(request.version(), request.businessDate());
        var descriptor = gateway.currentDefinition(request.objectKey(), Operation.READ);
        var document = gateway.read(descriptor.objectKey(), descriptor.version(), request.id());
        current(document.header().version() == request.version());
        var choices = new ArrayList<PushOptionVO>();
        var usages = ledger.byRule(request.expectedOrgId(), request.objectKey(), request.id());
        var targets = new HashMap<String, BillLookup>();
        Boolean writebackAllowed = null;
        for (var release : mapper.candidates(Set.of(request.objectKey()))) {
            var snapshot = decode(release);
            if (!descriptor.equals(snapshot.source()) || !available(snapshot, request.id(), release.ruleId())) {
                continue;
            }
            if (!snapshot.rule().writebacks().isEmpty()) {
                // 一次选单只涉及同一条源记录。无反写规则不要求源单保存权，有反写的规则共用一次行权限预检。
                if (writebackAllowed == null) {
                    writebackAllowed = canWriteback(descriptor, request.id());
                }
                if (!writebackAllowed) {
                    continue;
                }
            }
            try {
                execution.authorizeTarget(snapshot);
                var plan = execution.compile(snapshot);
                if (plan.matches(document, request.businessDate())) {
                    var entries = quantities.groups(plan, snapshot.target().objectKey(), document, usages.getOrDefault(release.ruleId(), List.of()), request.businessDate(), targets);
                    choices.add(new PushOptionVO(release.ruleId(), release.publishedVersion(), release.name(),
                            snapshot.target().objectKey(), snapshot.target().name(), snapshot.rule().allowRepeat(), !snapshot.rule().writebacks().isEmpty(),
                            entries.stream().map(PushQuantities.Group::option).toList(), PushGrouping.option(snapshot)));
                }
            } catch (BizException failure) {
                // 单条规则的依赖可能已更新、停用或对当前人不可见，不影响同一源单的其他规则。
                PushRelations.requireSkippable(failure);
            }
        }
        return List.copyOf(choices);
    }

    private boolean canWriteback(BillDescriptor source, long id) {
        try {
            execution.requireWriteback(source, id);
            return true;
        } catch (BizException failure) {
            PushRelations.requireSkippable(failure);
            return false;
        }
    }

    public List<PushRelationVO> relations(PushRelationsForm request) {
        organization(request.expectedOrgId());
        var descriptor = gateway.currentDefinition(request.objectKey(), Operation.READ);
        var header = gateway.authorizedHeader(descriptor.objectKey(), descriptor.version(), request.id());
        return relations.visible(header.orgId(), descriptor.objectKey(), header.item().id());
    }

    public Input load(PushExecuteForm request) {
        organization(request.expectedOrgId());
        validate(request.version(), request.businessDate());
        check(request.id() > 0 && request.ruleId() > 0 && request.publishedVersion() > 0 && request.requestId() != null
                && request.requestId().matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), "请提供下推规则、版本和有效的请求标识");
        var replay = replay(request);
        if (replay != null) {
            return new Input(null, null, null, replay, Map.of());
        }
        var snapshot = published(request);
        check(snapshot.rule().grouping() == null, "请通过分配预览确认分组下推");
        var source = gateway.read(request.objectKey(), snapshot.source().version(), request.id());
        current(source.header().version() == request.version());
        var plan = execution.compile(snapshot);
        check(available(snapshot, request.id(), request.ruleId()), "已有有效目标单，此规则不允许重复下推");
        return new Input(snapshot, source, plan, null, select(request, snapshot, plan, source));
    }

    private Map<String, Map<Long, BigDecimal>> select(PushExecuteForm request, ConversionSnapshot snapshot, ConversionCompiler.Plan plan, BillDocument source) {
        var usages = ledger.active(request.expectedOrgId(), request.objectKey(), request.id(), request.ruleId());
        var groups = quantities.groups(plan, snapshot.target().objectKey(), source, usages, request.businessDate());
        return PushQuantities.manual(groups, request.quantities());
    }

    public PushReceiptVO persist(PushExecuteForm request, Input input, BillDraft draft, Map<String, List<Long>> rowSources) {
        return persist(request, input, new PushExecution.Candidate(draft, rowSources));
    }

    public PushReceiptVO persist(PushExecuteForm request, Input input, PushExecution.Candidate candidate) {
        organization(request.expectedOrgId());
        var replay = replay(request);
        if (replay != null) {
            return replay;
        }
        var snapshot = published(request);
        current(snapshot.equals(input.snapshot()));
        var source = gateway.lockSource(request.objectKey(), snapshot.source().version(), request.id());
        current(input.source().equals(source));
        // 源单行锁在前。代码单据可能只持有共享锁，目标改量也不会推进源单版本，必须在规则锁内重查有效贡献。
        ledger.lock(request.expectedOrgId(), request.objectKey(), request.id(), request.ruleId());
        current(input.quantities().equals(select(request, snapshot, input.plan(), source)));
        check(available(snapshot, request.id(), request.ruleId()), "已有有效目标单，此规则不允许重复下推");
        var target = snapshot.target();
        var origin = new PushExecution.Origin(request.expectedOrgId(), user.getUserId(), request.ruleId(), request.publishedVersion(), request.businessDate(), request.requestId(), null);
        var created = execution.save(origin, source, snapshot, input.plan(), candidate, input.quantities());
        return new PushReceiptVO(target.objectKey(), target.name(), created.header().id(), created.header().number(), StandardBillStatus.SAVED.getValue().equals(created.header().billStatus()), false);
    }

    private boolean available(ConversionSnapshot snapshot, long id, long ruleId) {
        return execution.available(snapshot, user.getOrgId(), id, ruleId);
    }

    private PushReceiptVO replay(PushExecuteForm request) {
        // 重放要早于版本检查。首次反写可能已经推进源单版本，后续发布也不能改变原凭证。
        mapper.serialize("bill-push:request:" + request.expectedOrgId() + ":" + user.getUserId() + ":" + request.requestId());
        check(mapper.batch(request.expectedOrgId(), user.getUserId(), request.requestId()) == null, "请求标识已用于分组下推");
        var previous = mapper.request(request.expectedOrgId(), user.getUserId(), request.requestId());
        if (previous == null) {
            return null;
        }
        check(previous.getRuleId() == request.ruleId() && previous.getPublishedVersion() == request.publishedVersion()
                && previous.getSourceKey().equals(request.objectKey()) && previous.getSourceId() == request.id()
                && previous.getSourceVersion().equals(request.version()) && previous.getBusinessDate().equals(request.businessDate()),
                "同一下推请求标识不能用于不同参数");
        var source = gateway.currentDefinition(request.objectKey(), Operation.READ);
        var rows = ledger.requireReadable(previous.getId(), previous.getSourceKey(), previous.getTargetKey());
        check(PushQuantityLedger.original(rows).equals(PushQuantities.normalize(request.quantities())), "同一下推请求标识不能更换源行或数量");
        // 原规则每个反写绑定都有贡献记录，金额为零也保留。重放按原绑定复核当前保存权限，不受新版规则影响。
        if (!mapper.amounts(previous.getId()).isEmpty()) {
            execution.requireWriteback(source, request.id());
        } else {
            gateway.header(source.objectKey(), source.version(), request.id());
        }
        var target = gateway.currentDefinition(previous.getTargetKey(), Operation.CREATE_DRAFT);
        check(previous.getDeletedAt() == null, "本次下推生成的目标单已删除，请重新发起");
        // 定义锁仍由当前事务持有，已有目标的编辑资格与上下游联查共用同一套行权限和状态判断。
        long targetId = previous.getTargetId();
        var item = gateway.lookup(target.objectKey(), Set.of(targetId)).items().get(targetId);
        if (item == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "本次下推的目标单不存在或不可见");
        }
        return new PushReceiptVO(target.objectKey(), target.name(), targetId, item.number(), item.editable(), true);
    }

    private ConversionSnapshot published(PushExecuteForm request) {
        var release = mapper.published(request.ruleId(), request.publishedVersion(), request.objectKey());
        current(release != null);
        var snapshot = decode(release);
        execution.authorize(snapshot, request.id());
        return snapshot;
    }

    private ConversionSnapshot decode(Release release) {
        return json.readValue(release.definition(), ConversionSnapshot.class);
    }

    private void organization(long expected) {
        current(Objects.equals(user.getOrgId(), expected));
    }

    private static void validate(Integer version, LocalDate businessDate) {
        check(version != null && version >= 0 && businessDate != null && businessDate.getYear() > 0 && businessDate.getYear() <= 9999, "请提供源单版本和下推业务日期");
    }

    private static void current(boolean valid) {
        if (!valid) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "规则、组织、单据或引用已发生变化，请刷新后重试");
        }
    }
}
