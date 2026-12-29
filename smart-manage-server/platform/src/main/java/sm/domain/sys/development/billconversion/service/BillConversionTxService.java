package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.model.entity.BillConversionEntity;
import sm.domain.sys.development.billconversion.model.form.ConversionConstantForm;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm;
import sm.domain.sys.development.billconversion.model.form.ConversionRuleForm.Probe;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSimulationForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSourceForm;
import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billdesign.contract.BillConstantQuery;
import sm.domain.sys.development.billdesign.contract.BillDescriptor.Operation;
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
    private final BillConversionMapper mapper;
    private final BillObjectGateway gateway;
    private final CurrentUserContext user;
    private final JsonMapper json;
    private final ConversionCompiler compiler;
    private final ConversionPlanning planning;

    record Input(ConversionSnapshot snapshot, BillDocument source, ConversionCompiler.Plan plan, List<ConversionIssueVO> issues) {
    }

    public BillConversionEntity save(ConversionSaveForm request) {
        check(request.number() != null && request.number().matches("[a-z][A-Za-z0-9_]{0,63}"), "规则编码须以小写字母开头，限64位英文字母、数字和下划线");
        check(request.name() != null && !request.name().isBlank() && !request.name().contains("\0") && request.name().length() <= 100, "请填写100字以内的规则名称");
        var model = request.rule();
        var snapshot = lock(model, List.of());
        compiler.validateDraft(model, snapshot.source(), snapshot.target());
        String draft = json.writeValueAsString(snapshot);
        check(draft.length() <= 2_000_000, "转换规则内容过大");
        var entity = request.id() == null ? new BillConversionEntity() : current(request.id(), request.version());
        if (request.id() == null) {
            check(request.version() == null, "新建规则不能指定版本");
            entity.setVersion(0);
            entity.setPublishedVersion(0);
            entity.setCreateUser(user.getUserId());
            entity.setNumber(request.number());
            entity.setSourceKey(model.source().objectKey());
            entity.setTargetKey(model.target().objectKey());
        } else {
            check(entity.getNumber().equals(request.number()) && entity.getSourceKey().equals(model.source().objectKey()) && entity.getTargetKey().equals(model.target().objectKey()), "已保存的规则不能修改编码、源对象或目标对象");
        }
        entity.setName(request.name().strip());
        entity.setUpdateUser(user.getUserId());
        entity.setDraft(draft);
        entity.setSourceVersion(model.source().version());
        entity.setTargetVersion(model.target().version());
        entity.setChanged(entity.getPublishedVersion() == 0 || !Boolean.TRUE.equals(mapper.matchesRelease(entity)));
        if (request.id() == null) {
            try {
                mapper.insert(entity);
            } catch (DuplicateKeyException exception) {
                throw new BizException(ResultEnum.DATA_CONFLICT, "规则编码已存在", exception);
            }
        } else {
            conflict(mapper.updateById(entity) != 1);
        }
        return entity;
    }

    public BillConversionEntity publish(ConversionPublishForm request) {
        var entity = current(request.id(), request.version());
        var saved = json.readValue(entity.getDraft(), ConversionSnapshot.class);
        var snapshot = lock(saved.rule(), List.of());
        conflict(!snapshot.equals(saved));
        var issues = new ArrayList<ConversionIssueVO>();
        planning.compile(snapshot, List.of(), issues);
        if (!issues.isEmpty()) {
            throw new BizException(ResultEnum.PARAM_ERROR, issues.getFirst().message());
        }
        if (entity.getChanged()) {
            entity.setUpdateUser(user.getUserId());
            entity.setPublishedVersion(entity.getPublishedVersion() + 1);
            entity.setChanged(false);
            mapper.release(IdWorker.getId(), entity, user.getUserId());
            conflict(mapper.updateById(entity) != 1);
        }
        return entity;
    }

    public List<ConversionIssueVO> validate(ConversionRuleForm rule) {
        var issues = new ArrayList<ConversionIssueVO>();
        planning.compile(lock(rule, List.of()), List.of(), issues);
        return List.copyOf(issues);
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
        var snapshot = lock(request.rule(), request.probes());
        var issues = new ArrayList<ConversionIssueVO>();
        var plan = planning.compile(snapshot, request.probes(), issues);
        return new Input(snapshot, issues.isEmpty() ? read(request) : null, plan, List.copyOf(issues));
    }

    /** 映射和插件运行时不持锁。第二次读取也比较授权投影，关联资料变动不一定推进源单版本。 */
    public BillPreparation prepare(ConversionSimulationForm request, Input input, BillDraft draft) {
        organization(request.expectedOrgId());
        var snapshot = lock(request.rule(), request.probes());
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

    private ConversionSnapshot lock(ConversionRuleForm rule, List<Probe> probes) {
        compiler.checkStructure(rule, probes);
        var source = gateway.lockDefinition(rule.source().objectKey(), rule.source().version());
        var target = gateway.lockDefinition(rule.target().objectKey(), rule.target().version());
        check(source.operations().containsAll(List.of(Operation.QUERY, Operation.READ)), "源对象须支持查询和整单读取");
        check(target.operations().containsAll(List.of(Operation.CREATE_DRAFT, Operation.PREPARE_DRAFT)), "目标对象须支持新增和准备草稿");
        return new ConversionSnapshot(rule, source, target);
    }

    private BillConversionEntity current(Long id, Integer version) {
        check(id != null && version != null, "请选择已保存的规则和版本");
        var entity = mapper.lock(id);
        conflict(entity == null || !version.equals(entity.getVersion()));
        return entity;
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
