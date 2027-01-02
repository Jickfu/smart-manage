package sm.test;

import java.util.List;
import java.util.UUID;

import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.app.mapper.AppMapper;
import sm.domain.sys.base.attachment.mapper.AttachmentMapper;
import sm.domain.sys.base.attachment.mapper.BizAttachmentMapper;
import sm.domain.sys.base.common.helper.UserAuthorizationAccessor;
import sm.domain.sys.base.datascope.contract.UserDataScopeReader;
import sm.domain.sys.base.domain.mapper.DomainMapper;
import sm.domain.sys.base.domain.service.DomainReferenceService;
import sm.domain.sys.base.feature.mapper.FeatureMapper;
import sm.domain.sys.base.feature.service.FeatureReferenceService;
import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.menu.mapper.MenuMapper;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.permission.mapper.PermissionMapper;
import sm.domain.sys.base.role.mapper.AuthorizationQueryMapper;
import sm.domain.sys.base.role.service.AuthorizationQueryService;
import sm.domain.sys.development.appsolution.mapper.AppSolutionMapper;
import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceFormulaMapper;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceGroupMapper;
import sm.domain.sys.development.appworkspace.mapper.WorkspaceNavigationMapper;
import sm.domain.sys.development.billconversion.mapper.BillConversionMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.model.form.ConversionPublishForm;
import sm.domain.sys.development.billconversion.model.form.ConversionSaveForm;
import sm.domain.sys.development.billconversion.service.BillConversionService;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.mapper.BillExecutionMapper;
import sm.domain.sys.development.billdesign.mapper.BillFieldAccessMapper;
import sm.domain.sys.development.billdesign.mapper.BillResourceMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.domain.sys.development.billdesign.model.form.BillDesignForm;
import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.domain.sys.development.billdesign.service.BillDesignService;
import sm.domain.sys.development.billdesign.service.BillRuntimeService;
import sm.domain.sys.development.common.ApplicationUseCheck;
import sm.system.datascope.DataScope;
import sm.system.excel.ExcelWorkbookService;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.resource.AttachmentUploadPolicyProvider;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 复用正式设计发布、规则发布、单据写入和授权链。样板测试只需提供设计包和业务数据。 */
public abstract class BillConversionFixture {
    @EnableTransactionManagement
    static class Transactions {
    }

    protected final AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
    protected final JsonMapper json = JsonMapper.builder().build();
    protected final CurrentUserContext user = mock(CurrentUserContext.class);
    protected final PostgresWriteFixture database = new PostgresWriteFixture(AttachmentMapper.class, BizAttachmentMapper.class, NumberReferenceMapper.class, NumberRuleMapper.class, NumberRuleSegmentMapper.class, OrgMapper.class,
            BillResourceMapper.class, BillDesignMapper.class, BillExecutionMapper.class, BillFieldAccessMapper.class, BillConversionMapper.class, BillPushMapper.class, AppSolutionMapper.class, SolutionCandidateMapper.class, WorkspaceGroupMapper.class,
            WorkspaceNavigationMapper.class, WorkspaceFormulaMapper.class, AppMapper.class, DomainMapper.class, FeatureMapper.class, MenuMapper.class, PermissionMapper.class);
    protected final JdbcTemplate jdbc = database.jdbc;
    /** 可选领域可在同一事务、乐观锁与审计配置中注册自身单据的 Mapper。 */
    protected SqlSessionTemplate session;

    @BeforeEach
    protected void setup() throws Exception {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).startsWith("smart_manage_verify_");
        session = database.session("mapper/sys/base/role/AuthorizationQueryMapper.xml", "mapper/sys/base/attachment/AttachmentMapper.xml", "mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml", "mapper/sys/base/app/AppMapper.xml", "mapper/sys/base/feature/FeatureMapper.xml",
                "mapper/sys/base/menu/MenuMapper.xml", "mapper/sys/base/permission/PermissionMapper.xml");
        // 方案按应用过滤后，记录和总数都应由真实的分页 SQL 产生。
        session.getConfiguration().getInterceptors().stream()
                .filter(MybatisPlusInterceptor.class::isInstance).map(MybatisPlusInterceptor.class::cast).findFirst().orElseThrow()
                .addInnerInterceptor(new PaginationInnerInterceptor(DbType.POSTGRE_SQL));
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        when(user.getUserId()).thenReturn(1L);
        when(user.getOrgId()).thenReturn(1L);
        when(user.isAdministrator()).thenReturn(true);
        context.register(Transactions.class, AuthorizationQueryService.class);
        context.registerBean(AuthorizationQueryMapper.class, () -> session.getMapper(AuthorizationQueryMapper.class));
        NumberingFixture.register(context, session);
        context.registerBean(CurrentUserContext.class, () -> user);
        context.registerBean(UserAuthorizationAccessor.class, () -> mock(UserAuthorizationAccessor.class));
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(JsonMapper.class, () -> json);
        context.registerBean(BillConversionMapper.class, () -> session.getMapper(BillConversionMapper.class));
        context.registerBean(BillPushMapper.class, () -> session.getMapper(BillPushMapper.class));
        context.registerBean(BillResourceMapper.class, () -> session.getMapper(BillResourceMapper.class));
        context.registerBean(AttachmentUploadPolicyProvider.class, () -> mock(AttachmentUploadPolicyProvider.class));
        context.register(BusinessResourceRegistry.class);
        context.registerBean(UserDataScopeReader.class, () -> this::dataScope);
        context.registerBean(BillExecutionMapper.class, () -> session.getMapper(BillExecutionMapper.class));
        context.registerBean(BillFieldAccessMapper.class, () -> session.getMapper(BillFieldAccessMapper.class));
        context.registerBean(BillDesignMapper.class, () -> session.getMapper(BillDesignMapper.class));
        context.registerBean(AppSolutionMapper.class, () -> session.getMapper(AppSolutionMapper.class));
        context.registerBean(SolutionCandidateMapper.class, () -> session.getMapper(SolutionCandidateMapper.class));
        context.registerBean(PlatformTransactionManager.class, () -> database.transaction.getTransactionManager());
        context.registerBean(WorkspaceFormulaMapper.class, () -> session.getMapper(WorkspaceFormulaMapper.class));
        context.registerBean(WorkspaceGroupMapper.class, () -> session.getMapper(WorkspaceGroupMapper.class));
        context.registerBean(WorkspaceNavigationMapper.class, () -> session.getMapper(WorkspaceNavigationMapper.class));
        context.registerBean(AppMapper.class, () -> session.getMapper(AppMapper.class));
        context.registerBean(DomainMapper.class, () -> session.getMapper(DomainMapper.class));
        context.registerBean(MenuMapper.class, () -> session.getMapper(MenuMapper.class));
        context.registerBean(FeatureMapper.class, () -> session.getMapper(FeatureMapper.class));
        context.registerBean(PermissionMapper.class, () -> session.getMapper(PermissionMapper.class));
        context.registerBean(JdbcClient.class, () -> JdbcClient.create(jdbc));
        context.register(ApplicationUseCheck.class, FeatureReferenceService.class, DomainReferenceService.class);
        context.scan("sm.domain.sys.base.app.service", "sm.domain.sys.base.permission.service", "sm.domain.sys.base.menu.service", "sm.domain.sys.base.menu.converter",
                "sm.domain.sys.development.report.service",
                "sm.domain.sys.development.billprint.service",
                "sm.domain.sys.development.appworkspace.service", "sm.domain.sys.development.appworkspace.converter",
                "sm.domain.sys.development.appsolution.service", "sm.domain.sys.development.appsolution.converter");
        registerProviders();
        context.register(ExcelWorkbookService.class);
        context.registerBean(FileArtifactGateway.class, () -> mock(FileArtifactGateway.class));
        context.registerBean(sm.system.storage.FileStorageServiceFactory.class, () -> mock(sm.system.storage.FileStorageServiceFactory.class));
        context.scan("sm.domain.sys.development.billexchange.service");
        AttachmentFixture.register(context, session, operator);
        context.scan("sm.domain.sys.development.formula.service", "sm.domain.sys.development.billdesign.service", "sm.domain.sys.development.billdesign.plugin",
                "sm.domain.sys.development.billconversion.service", "sm.domain.sys.development.billconversion.plugin",
                "sm.domain.sys.development.billconversion.converter");
        context.refresh();
    }

    protected abstract void registerProviders();

    protected DataScope dataScope(long userId, long orgId, String resource, String action) {
        return new DataScope(false, true, java.util.Set.of(), userId);
    }

    @AfterEach
    protected void close() {
        context.close();
    }

    protected void publishDesign(String document, boolean workflowEnabled) {
        var file = json.readTree(document);
        var node = (tools.jackson.databind.node.ObjectNode) file.required("definition");
        node.put("workflowEnabled", workflowEnabled);
        var definition = json.treeToValue(node, BillDefinitionForm.class);
        var designs = context.getBean(BillDesignService.class);
        // 按样板声明的格式模拟导入，未声明格式的手写用例继续走旧客户端校验。
        Integer supported = file.has("schemaVersion") ? file.required("schemaVersion").intValue() : null;
        var saved = designs.save(new BillDesignForm(null, null, definition, null, null, null, null, supported));
        designs.publish(new BillDesignForm(definition.objectKey(), saved.version(), null));
    }

    protected record Published(long id, int version) {
    }

    protected Published publishConversion(String document, Published previous) {
        var service = context.getBean(BillConversionService.class);
        var request = json.readValue(document, ConversionSaveForm.class);
        var saved = service.save(previous == null ? request : new ConversionSaveForm(previous.id(), previous.version(), request.number(), request.name(), request.rule()));
        var released = service.publish(new ConversionPublishForm(saved.id(), saved.version()));
        return new Published(released.id(), released.version());
    }

    protected long submit(String key, BillDraft draft) {
        var rows = new java.util.LinkedHashMap<String, List<BillSaveForm.Row>>();
        draft.entries().forEach((entry, items) -> rows.put(entry, items.stream().map(values -> new BillSaveForm.Row(null, values)).toList()));
        var command = new BillSaveForm(key, 1, draft.expectedOrgId(), null, null, draft.bizDate(), draft.values(), rows, UUID.randomUUID());
        return Long.parseLong(context.getBean(BillRuntimeService.class).submit(command));
    }

    protected void grant(List<String> numbers) {
        when(context.getBean(UserAuthorizationAccessor.class).permissionNumbers(1L, 1L)).thenReturn(numbers);
    }
}
