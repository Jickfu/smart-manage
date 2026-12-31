package sm.domain.sys.base.datascope.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeEntity;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeOrgEntity;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.OrganizationMemberReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.system.datascope.DataScopeResolver;
import sm.system.exception.BizException;
import sm.system.resource.AttachmentUploadPolicyProvider;
import sm.system.resource.BusinessResourceAccessPolicy;
import sm.system.resource.BusinessResourceRegistration;
import sm.system.resource.BusinessResourceRegistry;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DataScopeServiceTests {
    private static final String RESOURCE = "test.base.document";

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsMissingResourcesAndUndeclaredActionsBeforeDefaultScope(boolean administrator) {
        var context = mock(CurrentUserContext.class);
        when(context.isAdministrator()).thenReturn(administrator);
        var rules = mock(RoleDataScopeMapper.class);
        var service = new DataScopeService(context, rules, mock(RoleDataScopeOrgMapper.class),
                mock(OrgReferenceReader.class), resources());
        assertThrows(BizException.class, () -> service.resolve(null, "VIEW"));
        assertThrows(BizException.class, () -> service.resolve("test.base.unknown", "VIEW"));
        assertThrows(BizException.class, () -> service.resolve("test.base.asset", "VIEW"));
        assertThrows(BizException.class, () -> service.resolve(RESOURCE, null));
        assertThrows(BizException.class, () -> service.resolve(RESOURCE, "UNKNOWN"));
        verifyNoInteractions(rules);
    }

    @Test
    void resourceRegistrationsMayDependOnResolverDuringSpringAssembly() {
        try (var application = new AnnotationConfigApplicationContext()) {
            var context = mock(CurrentUserContext.class);
            when(context.getUserId()).thenReturn(7L);
            when(context.isAdministrator()).thenReturn(true);
            application.registerBean(CurrentUserContext.class, () -> context);
            application.registerBean(RoleDataScopeMapper.class, () -> mock(RoleDataScopeMapper.class));
            application.registerBean(RoleDataScopeOrgMapper.class, () -> mock(RoleDataScopeOrgMapper.class));
            application.registerBean(OrgReferenceReader.class, () -> mock(OrgReferenceReader.class));
            application.registerBean(AttachmentUploadPolicyProvider.class, () -> mock(AttachmentUploadPolicyProvider.class));
            application.register(BusinessResourceRegistry.class, DataScopeService.class);
            // 与业务单据一致，注册授权器需要先取得范围解析器。
            application.registerBean(BusinessResourceRegistration.class, () -> {
                application.getBean(DataScopeResolver.class);
                return registration(RESOURCE, true);
            });
            application.refresh();
            assertTrue(application.getBean(DataScopeResolver.class).resolve(RESOURCE, "VIEW").all());
        }
    }

    @Test
    void explicitMemberScopeIgnoresTheCurrentAdminAndRechecksTheOriginalAssignment() {
        var session = mock(CurrentUserContext.class);
        var mapper = mock(RoleDataScopeMapper.class);
        when(mapper.selectEffectiveRules(7L, 20L, RESOURCE, "VIEW")).thenReturn(List.of(rule(1L, "ORG")));
        var users = mock(UserReferenceReader.class);
        var members = mock(OrganizationMemberReader.class);
        when(users.requireEnabled(7L)).thenReturn(new UserReference(7L, "person", "申请人", "person", null, true));
        when(members.availableOrgIds(7L)).thenReturn(List.of(20L));
        var registry = resources();
        var service = new UserDataScopeService(registry.getObject(), users, members,
                new DataScopeService(session, mapper, mock(RoleDataScopeOrgMapper.class), mock(OrgReferenceReader.class), registry));
        var scope = service.resolveFor(7L, 20L, RESOURCE, "VIEW");
        assertEquals(7L, scope.currentUserId());
        assertEquals(Set.of(20L), scope.orgIds());
        assertFalse(scope.all());
        when(members.availableOrgIds(7L)).thenReturn(List.of(21L));
        assertThrows(BizException.class, () -> service.resolveFor(7L, 20L, RESOURCE, "VIEW"));
        verifyNoInteractions(session);
    }

    @Test
    void administratorAlwaysResolvesAll() {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(1L);
        when(context.isAdministrator()).thenReturn(true);
        DataScopeService service = new DataScopeService(context, mock(RoleDataScopeMapper.class),
                mock(RoleDataScopeOrgMapper.class),
                mock(OrgReferenceReader.class), resources());

        var scope = service.resolve(RESOURCE, "VIEW");

        assertTrue(scope.all());
        assertTrue(scope.selfIncluded());
    }

    @Test
    void multipleRoleScopesAreCombinedAsAllowUnion() {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOrgId()).thenReturn(20L);
        RoleDataScopeMapper mapper = mock(RoleDataScopeMapper.class);
        RoleDataScopeEntity orgRule = rule(-1L, "ORG");
        RoleDataScopeEntity selfRule = rule(-2L, "SELF");
        when(mapper.selectEffectiveRules(10L, 20L, RESOURCE, "VIEW"))
                .thenReturn(List.of(orgRule, selfRule));
        DataScopeService service = new DataScopeService(context, mapper,
                mock(RoleDataScopeOrgMapper.class),
                mock(OrgReferenceReader.class), resources());

        var scope = service.resolve(RESOURCE, "VIEW");

        assertFalse(scope.all());
        assertTrue(scope.selfIncluded());
        assertEquals(java.util.Set.of(20L), scope.orgIds());
    }

    @Test
    void repeatedSubtreesReadOnceAndAllAvoidsOrganizationQueries() {
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOrgId()).thenReturn(20L);
        var rules = mock(RoleDataScopeMapper.class);
        var custom = mock(RoleDataScopeOrgMapper.class);
        var organizations = mock(OrgReferenceReader.class);
        when(organizations.requireScopeIds(20L, true)).thenReturn(List.of(20L, 21L));
        when(rules.selectEffectiveRules(10L, 20L, RESOURCE, "VIEW"))
                .thenReturn(List.of(rule(1L, "ORG_AND_CHILDREN"), rule(2L, "CUSTOM_ORGS"), rule(3L, "ALL")))
                .thenReturn(List.of(rule(1L, "ORG_AND_CHILDREN"), rule(2L, "ORG_AND_CHILDREN"), rule(3L, "SELF")));
        var service = new DataScopeService(context, rules, custom, organizations, resources());
        assertTrue(service.resolve(RESOURCE, "VIEW").all());
        verifyNoInteractions(organizations, custom);
        var scope = service.resolve(RESOURCE, "VIEW");
        assertEquals(java.util.Set.of(20L, 21L), scope.orgIds());
        assertTrue(scope.selfIncluded());
        verify(organizations).requireScopeIds(20L, true);
        verifyNoInteractions(custom);
    }

    @Test
    void customAndSubtreeScopesCombineWithoutLeakingIntoNextOrganization() {
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(10L);
        when(context.getOrgId()).thenReturn(20L, 30L);
        var rules = mock(RoleDataScopeMapper.class);
        var custom = mock(RoleDataScopeOrgMapper.class);
        var organizations = mock(OrgReferenceReader.class);
        when(rules.selectEffectiveRules(10L, 20L, RESOURCE, "VIEW"))
                .thenReturn(List.of(rule(1L, "SELF"), rule(2L, "CUSTOM_ORGS"), rule(3L, "ORG_AND_CHILDREN")));
        when(organizations.requireScopeIds(20L, true)).thenReturn(List.of(20L, 21L));
        var relation = new RoleDataScopeOrgEntity();
        relation.setScopeRuleId(2L);
        relation.setOrgId(45L);
        when(custom.selectList(any())).thenReturn(List.of(relation));
        var service = new DataScopeService(context, rules, custom, organizations, resources());
        var first = service.resolve(RESOURCE, "VIEW");
        assertEquals(Set.of(20L, 21L, 45L), first.orgIds());
        assertTrue(first.selfIncluded());
        var next = service.resolve(RESOURCE, "VIEW");
        assertFalse(next.all());
        assertFalse(next.selfIncluded());
        assertTrue(next.orgIds().isEmpty());
        verify(rules).selectEffectiveRules(10L, 30L, RESOURCE, "VIEW");
        verify(custom).selectList(any());
    }

    private ObjectProvider<BusinessResourceRegistry> resources() {
        var factory = new DefaultListableBeanFactory();
        factory.registerSingleton("resources", new BusinessResourceRegistry(
                List.of(registration(RESOURCE, true), registration("test.base.asset", false)), mock(AttachmentUploadPolicyProvider.class)));
        return factory.getBeanProvider(BusinessResourceRegistry.class);
    }

    private BusinessResourceRegistration registration(String type, boolean scoped) {
        var registration = mock(BusinessResourceRegistration.class);
        when(registration.resourceType()).thenReturn(type);
        when(registration.enabled()).thenReturn(true);
        when(registration.objectPrefix()).thenReturn("biz/" + type.replace('.', '/'));
        when(registration.accessPolicy()).thenReturn(mock(BusinessResourceAccessPolicy.class));
        when(registration.supportsDataScope()).thenReturn(scoped);
        when(registration.dataScopeActions()).thenReturn(Set.of("VIEW"));
        return registration;
    }

    private RoleDataScopeEntity rule(Long id, String type) {
        RoleDataScopeEntity rule = new RoleDataScopeEntity();
        rule.setId(id);
        rule.setScopeType(type);
        return rule;
    }
}
