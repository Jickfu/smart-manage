package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import sm.domain.sys.development.appsolution.contract.SolutionOwnership;
import sm.domain.sys.development.appworkspace.contract.WorkspaceGrouping;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionFileForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionFileVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDocument;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.domain.sys.development.billdesign.contract.BillPage;
import sm.domain.sys.development.billdesign.contract.BillPreparation;
import sm.domain.sys.development.billdesign.contract.BillQuery;
import sm.domain.sys.development.billdesign.contract.BillReferencePage;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.sys.development.billconversion.service.ConversionStructure.check;

@Service
@RequiredArgsConstructor
@Transactional(rollbackFor = Exception.class)
class BillConversionTxService {
    private final SolutionOwnership ownership;
    private final WorkspaceGrouping grouping;
    private final BillObjectGateway gateway;
    private final CurrentUserContext user;
    private final ConversionPlanning planning;
    private final ConversionWriter writer;
    private final List<sm.domain.sys.development.billconversion.contract.ConversionStatistics.Publication> statistics;

    record Input(ConversionSnapshot snapshot, BillDocument source, ConversionCompiler.Plan plan, List<ConversionIssueVO> issues) {
    }

    public BillConversionEntity save(ConversionSaveForm request) {
        var saved = writer.save(request);
        if (request.workspaceGroupId() != null) {
            ConversionStructure.check(request.id() == null, "已保存规则请从应用开发调整分组");
            String source = saved.getSourceKey();
            grouping.assign(source.substring(0, source.lastIndexOf('.')), "RULE", saved.getId().toString(), request.workspaceGroupId());
        }
        return saved;
    }

    public BillConversionEntity publish(ConversionPublishForm request) {
        var entity = writer.current(request.id(), request.version());
        ownership.requireLocalPublication("RULE", entity.getNumber());
        var published = writer.publish(entity);
        statistics.forEach(consumer -> consumer.verify(published.getSourceKey(), published.getNumber()));
        return published;
    }

    public List<ConversionIssueVO> validate(ConversionRuleForm rule) {
        var issues = new ArrayList<ConversionIssueVO>();
        planning.compile(planning.lock(rule, List.of()), List.of(), issues);
        return List.copyOf(issues);
    }

    /** 仅从本地已发布目录获取快照。校验与正式发布使用相同约束，不保留规则编码或创建草稿。 */
    public ConversionFileVO validateFile(ConversionFileForm request) {
        var snapshot = planning.lock(request.rule(), List.of());
        writer.validateDraft(snapshot);
        // 在查找本地常量前拒绝跨库内码，避免另一个环境中相同的 ID 被当成同一份资料。
        ConversionConstants.requirePortable(snapshot, request.number());
        writer.validatePublication(snapshot);
        return new ConversionFileVO(request.number(), request.name().strip(), snapshot.rule(), snapshot.source(), snapshot.target());
    }

    public BillPage sourcePage(ConversionSourceForm request) {
        organization(request.expectedOrgId());
        return gateway.query(request.objectKey(), request.version(), new BillQuery(request.pageNum(), request.pageSize(), request.number()));
    }

    public BillReferencePage constantPage(ConversionConstantForm request) {
        organization(request.expectedOrgId());
        check(request.ids() == null || request.ids().stream().allMatch(item -> item != null && item > 0), "请核对资料标识");
        return gateway.constantPage(request.objectKey(), request.version(), request.scope(), request.fieldId(),
                new BillConstantQuery(request.pageNum(), request.pageSize(), request.keyword(), null, request.ids()));
    }

    public Input load(ConversionSimulationForm request) {
        organization(request.expectedOrgId());
        check(request.sourceVersion() != null && request.sourceId() > 0 && request.businessDate() != null && request.businessDate().getYear() > 0 && request.businessDate().getYear() <= 9999, "请提供源单、版本和业务日期");
        var snapshot = planning.lock(request.rule(), request.probes());
        var issues = new ArrayList<ConversionIssueVO>();
        var plan = planning.compile(snapshot, request.probes(), issues);
        return new Input(snapshot, issues.isEmpty() ? read(request) : null, plan, List.copyOf(issues));
    }

    /** 映射和插件运行时不持锁。第二次读取也比较授权投影，关联资料变动不一定推进源单版本。 */
    public BillPreparation prepare(ConversionSimulationForm request, Input input, BillDraft draft) {
        organization(request.expectedOrgId());
        var snapshot = planning.lock(request.rule(), request.probes());
        conflict(!snapshot.equals(input.snapshot()) || !input.source().equals(read(request)));
        if (draft == null) {
            return null;
        }
        var target = snapshot.target();
        return gateway.prepareDraft(target.objectKey(), target.version(), draft);
    }

    private BillDocument read(ConversionSimulationForm request) {
        var source = request.rule().source();
        var document = gateway.read(source.objectKey(), source.version(), request.sourceId());
        conflict(document.header().version() != request.sourceVersion());
        return document;
    }

    private void organization(long expected) {
        conflict(!Objects.equals(user.getOrgId(), expected));
    }

    private static void conflict(boolean changed) {
        if (changed) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "规则、组织、单据或引用数据已变化，请刷新后重试");
        }
    }
}
