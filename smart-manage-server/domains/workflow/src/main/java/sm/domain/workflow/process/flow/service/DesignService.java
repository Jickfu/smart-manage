package sm.domain.workflow.process.flow.service;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.feature.contract.FeaturePathReader;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.converter.FlowConverter;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.DesignMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.model.entity.BindingEntity;
import sm.domain.workflow.process.flow.model.entity.DesignEntity;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.domain.workflow.process.flow.model.form.BindingEnableForm;
import sm.domain.workflow.process.flow.model.form.BindingForm;
import sm.domain.workflow.process.flow.model.form.BindingHistoryForm;
import sm.domain.workflow.process.flow.model.form.DesignDeleteForm;
import sm.domain.workflow.process.flow.model.form.DesignForm;
import sm.domain.workflow.process.flow.model.form.FlowPageForm;
import sm.domain.workflow.process.flow.model.form.PublishForm;
import sm.domain.workflow.process.flow.model.form.ReleaseAuthorizationForm;
import sm.domain.workflow.process.flow.model.form.SimulationForm;
import sm.domain.workflow.process.flow.model.vo.BindingDetailVO;
import sm.domain.workflow.process.flow.model.vo.BindingHistoryVO;
import sm.domain.workflow.process.flow.model.vo.BindingPreviewVO;
import sm.domain.workflow.process.flow.model.vo.BindingVO;
import sm.domain.workflow.process.flow.model.vo.BusinessServiceVO;
import sm.domain.workflow.process.flow.model.vo.BusinessVO;
import sm.domain.workflow.process.flow.model.vo.DesignVO;
import sm.domain.workflow.process.flow.model.vo.ScriptPreviewVO;
import sm.domain.workflow.process.flow.model.vo.SimulationVO;
import sm.system.aop.log.BizLog;
import sm.system.entity.BaseEntity;
import sm.system.exception.BizException;
import sm.system.query.ListQueryUtil;
import sm.system.response.PageData;
import sm.system.response.ResultEnum;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.security.context.CurrentUserContext;

import static sm.domain.workflow.process.flow.service.FlowRules.text;

@Service
@RequiredArgsConstructor
public class DesignService {
    private final DesignMapper designs;
    private final ReleaseMapper releases;
    private final BindingMapper bindings;
    private final CurrentUserContext current;
    private final BusinessDirectory businesses;
    private final FlowConverter converter;
    private final DesignTxService commands;
    private final SubmissionService submissions;
    private final OrgReferenceReader organizations;
    private final ScriptRunner scripts;
    private final FeaturePathReader features;
    private final UserReferenceReader users;
    private final FlowPrivilegeService privilege;

    @AdministratorOnly
    @BizLog(value = "试算流程脚本", recordRequest = false, recordResponse = false)
    public ScriptPreviewVO tryScript(SimulationForm form) {
        var result = new ScriptPreviewVO();
        var providers = businesses.designProviders(features, form.getBusinessType(), boundType(form.getDefinitionId(), form.getBusinessType()));
        result.setResult(FlowGraph.tryScript(providers.source(), form.getModel(), form.getNodeId(),
                form.getVariables() == null ? Map.of() : form.getVariables(), scripts, providers.available()));
        return result;
    }

    public BindingPreviewVO simulateBinding(SimulationForm form) {
        var provider = businesses.requireDesign(form.getBusinessType());
        Long orgId = form.getOrgId();
        FlowRules.check(orgId != null, "请选择模拟组织");
        boolean administrator = current.isAdministrator();
        if (!administrator && !orgId.equals(current.getOrgId())) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "仅能模拟当前组织的方案");
        }
        organizations.requireAvailable(orgId);
        Map<String, String> samples = form.getVariables() == null ? Map.of() : form.getVariables();
        FlowRules.check(samples.keySet().stream().allMatch(key -> provider.conditionFields().containsKey(key) || provider.detailFields().containsKey(key)), "请使用当前单据已声明的字段");
        var result = new BindingPreviewVO();
        BindingEntity selection;
        ReleaseEntity release;
        try {
            selection = submissions.match(provider, orgId, samples);
            release = require(releases.selectById(selection.getReleaseId()));
            FlowPrivilegeService.requireAuthorized(release);
        } catch (BizException failure) {
            result.setReason(failure.getMessage());
            return result;
        }
        result.setMatched(true);
        if (administrator || orgId.equals(selection.getOrgId()) && !Boolean.TRUE.equals(selection.getIncludeChildren())) {
            result.setBinding(assembleBinding(selection, release));
            result.setReason("已按优先级匹配唯一方案");
        } else {
            result.setReason("已匹配适用的上级或全局方案");
        }
        return result;
    }

    public List<BusinessVO> businesses() {
        return businesses.visibleBusinesses(features);
    }

    public PageData<BusinessVO> businessPage(FlowPageForm form) {
        String keyword = Objects.toString(form.getKeyword(), "").strip().toLowerCase(Locale.ROOT);
        var scope = catalogScope(form);
        var matches = businesses().stream()
                .filter(view -> scope.test(view.getKey()))
                .filter(view -> keyword.isEmpty() || Stream.of(view.getKey(), view.getName(), view.getDomainName(), view.getAppName(), view.getFeatureKey(), view.getFeatureName())
                        .anyMatch(field -> field.toLowerCase(Locale.ROOT).contains(keyword)))
                .toList();
        return catalogPage(form, matches);
    }

    @AdministratorOnly
    public PageData<BusinessServiceVO> servicePage(FlowPageForm form) {
        String keyword = Objects.toString(form.getKeyword(), "").strip().toLowerCase(Locale.ROOT);
        var scope = catalogScope(form);
        // 当前单据决定可用服务，左树只能进一步缩小提供方范围。
        var matches = businesses.selectableServices(form.getBusinessType(), features, boundType(form.getDefinitionId(), form.getBusinessType())).stream()
                .filter(service -> scope.test(service.owner()))
                .filter(service -> keyword.isEmpty() || Stream.of(service.code(), service.name(), service.owner(), service.ownerName(),
                        service.domainName(), service.appName(), service.featureName())
                        .anyMatch(field -> field.toLowerCase(Locale.ROOT).contains(keyword)))
                .toList();
        return catalogPage(form, matches);
    }

    private static Predicate<String> catalogScope(FlowPageForm form) {
        // “全部”可能携带应用内的全部业务标识。每次请求只建一次索引，省略范围与显式空范围仍须区分。
        var types = form.getBusinessTypes();
        return types == null ? key -> true : new HashSet<>(types)::contains;
    }

    private static <Item> PageData<Item> catalogPage(FlowPageForm form, List<Item> matches) {
        long offset = (form.getPageNum() - 1L) * form.getPageSize();
        return PageData.of(matches.size(), form.getPageNum(), form.getPageSize(), matches.stream().skip(offset).limit(form.getPageSize()).toList());
    }

    private String boundType(Long definitionId, String businessType) {
        if (definitionId == null) {
            return null;
        }
        String bound = require(designs.selectById(definitionId)).getBusinessType();
        FlowRules.check(bound.equals(businessType), "业务单据与流程定义不匹配");
        return bound;
    }

    public SimulationVO simulate(SimulationForm form) {
        // 模拟虽不执行写入，校验受限草稿仍与保存、发布使用同一管理员边界。
        if (FlowGraph.restricted(form.getModel())) {
            privilege.reviewDraft(form.getModel());
        }
        var providers = businesses.designProviders(features, form.getBusinessType(), boundType(form.getDefinitionId(), form.getBusinessType()));
        return new FlowGraph(providers.source(), form.getModel(), providers.available())
                .simulate(form.getVariables() == null ? Map.of() : form.getVariables());
    }

    public PageData<DesignVO> designs(FlowPageForm form) {
        // 列表仅承载目录，脚本、条件和人员配置须通过独立详情权限读取。
        var query = new LambdaQueryWrapper<DesignEntity>().select(DesignEntity.class, field -> !"model".equals(field.getProperty()));
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> group.like(DesignEntity::getCode, keyword).or().like(DesignEntity::getName, keyword));
        }
        query.eq(form.getBusinessType() != null, DesignEntity::getBusinessType, form.getBusinessType());
        if (form.getBusinessTypes() != null) {
            if (form.getBusinessTypes().isEmpty()) {
                return PageData.of(0, form.getPageNum(), form.getPageSize(), List.of());
            }
            query.in(DesignEntity::getBusinessType, form.getBusinessTypes());
        }
        ListQueryUtil.apply(query, form, Map.of("createTime", ListQueryUtil.dateTime(DesignEntity::getCreateTime, true), "code", ListQueryUtil.string(DesignEntity::getCode, true), "name", ListQueryUtil.string(DesignEntity::getName, true),
                "businessType", ListQueryUtil.string(DesignEntity::getBusinessType, true), "updateTime", ListQueryUtil.dateTime(DesignEntity::getUpdateTime, true),
                "publishedVersion", ListQueryUtil.number(DesignEntity::getPublishedVersion, true)));
        var page = designs.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query.orderByDesc(DesignEntity::getId));
        var names = auditNames(page.getRecords());
        return pageData(page, row -> {
            var view = converter.toDesign(row);
            view.setCreateUserName(names.get(row.getCreateUser()));
            view.setUpdateUserName(names.get(row.getUpdateUser()));
            return view;
        });
    }

    // 仅对已通过范围校验的本页结果批量解析姓名，账号停用不影响历史显示。
    private Map<Long, String> auditNames(List<? extends BaseEntity> rows) {
        var ids = rows.stream().flatMap(row -> Stream.of(row.getCreateUser(), row.getUpdateUser())).filter(Objects::nonNull).collect(Collectors.toSet());
        return users.findByIds(ids).values().stream().collect(Collectors.toMap(UserReference::id, UserReference::name));
    }

    static boolean hasKeyword(FlowPageForm form) {
        return form.getKeyword() != null && !form.getKeyword().isBlank();
    }

    static <Item, View> PageData<View> pageData(Page<Item> page, Function<Item, View> convert) {
        return PageData.of(page.getTotal(), page.getCurrent(), page.getSize(), page.getRecords().stream().map(convert).toList());
    }

    public DesignVO detail(Long id) {
        var view = assembleReadable(converter.toDesign(require(designs.selectById(id))), current.isAdministrator());
        view.setBoundBusiness(businesses.boundBusiness(view.getBusinessType(), features));
        return view;
    }

    private DesignVO assembleReadable(DesignVO view, boolean administrator) {
        view.setModel(administrator ? FlowGraph.versionedModel(view.getModel()) : FlowGraph.withoutScriptSource(view.getModel()));
        return view;
    }

    public List<DesignVO> versions(Long id) {
        boolean administrator = current.isAdministrator();
        return releases.selectList(new LambdaQueryWrapper<ReleaseEntity>().eq(ReleaseEntity::getDefinitionId, id)
                .orderByDesc(ReleaseEntity::getPublishedVersion)).stream().map(row -> assembleReadable(converter.toPublished(row), administrator)).toList();
    }

    @AdministratorOnly
    @BizLog(value = "变更流程版本的自动执行授权", recordResponse = false)
    public void authorize(ReleaseAuthorizationForm form) {
        commands.authorize(form);
    }

    @BizLog(value = "保存流程设计", recordRequest = false, recordResponse = false)
    public DesignVO save(DesignForm form) {
        text(form.getModel(), "流程图", 524288);
        return commands.save(form);
    }

    @BizLog(value = "删除未发布流程草稿", recordResponse = false)
    public void delete(DesignDeleteForm form) {
        commands.delete(form);
    }

    @BizLog(value = "发布流程版本", recordRequest = false, recordResponse = false)
    public DesignVO publish(PublishForm form) {
        return assembleReadable(converter.toPublished(commands.publish(form)), true);
    }

    public PageData<BindingVO> bindings(FlowPageForm form) {
        var query = new LambdaQueryWrapper<BindingEntity>();
        if (!current.isAdministrator()) {
            query.eq(BindingEntity::getOrgId, current.getOrgId()).eq(BindingEntity::getIncludeChildren, false);
        }
        if (hasKeyword(form)) {
            String keyword = ListQueryUtil.escapeLike(form.getKeyword().strip());
            query.and(group -> group.like(BindingEntity::getName, keyword).or().like(BindingEntity::getDefinitionName, keyword));
        }
        query.eq(form.getBusinessType() != null, BindingEntity::getBusinessType, form.getBusinessType());
        query.eq(form.getDefinitionId() != null, BindingEntity::getDefinitionId, form.getDefinitionId());
        ListQueryUtil.apply(query, form, Map.of("createTime", ListQueryUtil.dateTime(BindingEntity::getCreateTime, true), "name", ListQueryUtil.string(BindingEntity::getName, true), "priority", ListQueryUtil.number(BindingEntity::getPriority, true),
                "enabled", ListQueryUtil.bool(BindingEntity::getEnabled, true), "orgName", ListQueryUtil.string(BindingEntity::getOrgName, true), "updateTime", ListQueryUtil.dateTime(BindingEntity::getUpdateTime, true)));
        var page = bindings.selectPage(new Page<>(form.getPageNum(), form.getPageSize()), query.orderByDesc(BindingEntity::getId));
        var names = auditNames(page.getRecords());
        var versions = bindingVersions(page.getRecords());
        return pageData(page, row -> {
            var view = assembleBinding(row, require(versions.get(row.getReleaseId())));
            view.setCreateUserName(names.get(row.getCreateUser()));
            view.setUpdateUserName(names.get(row.getUpdateUser()));
            return view;
        });
    }

    private Map<Long, ReleaseEntity> bindingVersions(List<BindingEntity> entries) {
        if (entries.isEmpty()) {
            return Map.of();
        }
        // 普通版本的授权字段为 null。保留版本行以区分缺失记录，批量投影时不读取流程图和脚本。
        var ids = entries.stream().map(BindingEntity::getReleaseId).collect(Collectors.toSet());
        return releases.selectList(new LambdaQueryWrapper<ReleaseEntity>()
                .select(ReleaseEntity::getId, ReleaseEntity::getAutomationAuthorized)
                .in(ReleaseEntity::getId, ids)).stream().collect(Collectors.toMap(ReleaseEntity::getId, Function.identity()));
    }

    private BindingVO assembleBinding(BindingEntity entry, ReleaseEntity release) {
        var view = converter.toBinding(entry);
        view.setAutomationAuthorized(release.getAutomationAuthorized());
        view.setCondition(FlowRules.editableCondition(entry.getCondition()));
        return view;
    }

    public BindingDetailVO binding(Long id) {
        var entry = require(bindings.selectById(id));
        scope(current, entry);
        var view = converter.toBindingDetail(entry);
        view.setAutomationAuthorized(require(bindingVersions(List.of(entry)).get(entry.getReleaseId())).getAutomationAuthorized());
        view.setBoundBusiness(businesses.boundBusiness(entry.getBusinessType(), features));
        view.setCondition(FlowRules.editableCondition(entry.getCondition()));
        return view;
    }

    public PageData<BindingHistoryVO> bindingHistory(BindingHistoryForm form) {
        scope(current, require(bindings.selectById(form.getBindingId())));
        boolean administrator = current.isAdministrator();
        var page = bindings.selectHistoryPage(new Page<>(form.getPageNum(), form.getPageSize()), form.getBindingId(),
                administrator, administrator ? null : current.getOrgId());
        var operators = users.findByIds(page.getRecords().stream().map(BindingHistoryVO::getActorId).collect(Collectors.toSet()));
        return pageData(page, change -> {
            var operator = operators.get(change.getActorId());
            if (operator != null) {
                change.setActorName(operator.name());
            }
            var before = change.getBefore();
            if (before != null) {
                before.setCondition(FlowRules.editableCondition(before.getCondition()));
            }
            var after = change.getAfter();
            after.setCondition(FlowRules.editableCondition(after.getCondition()));
            return change;
        });
    }

    static void scope(CurrentUserContext current, BindingEntity entry) {
        if (!current.isAdministrator() && (!current.getOrgId().equals(entry.getOrgId()) || Boolean.TRUE.equals(entry.getIncludeChildren()))) {
            throw new BizException(ResultEnum.PERMISSION_ERROR, "仅能维护当前组织的方案");
        }
    }

    static <Item> Item require(Item value) {
        if (value == null) {
            throw new BizException(ResultEnum.NOT_FOUND, "流程记录不存在");
        }
        return value;
    }

    @BizLog(value = "保存组织流程方案", recordRequest = false, recordResponse = false)
    public BindingDetailVO saveBinding(BindingForm form) {
        return commands.saveBinding(form);
    }

    @BizLog(value = "变更流程方案启用状态", recordRequest = false, recordResponse = false)
    public void enable(BindingEnableForm form) {
        commands.enable(form);
    }
}
