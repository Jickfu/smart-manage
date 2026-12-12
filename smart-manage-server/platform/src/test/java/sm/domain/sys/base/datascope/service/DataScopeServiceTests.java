package sm.domain.sys.base.datascope.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.datascope.mapper.RoleDataScopeMapper;
import sm.domain.sys.base.datascope.mapper.RoleDataScopeOrgMapper;
import sm.domain.sys.base.datascope.model.entity.RoleDataScopeEntity;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.system.security.context.CurrentUserContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DataScopeServiceTests {
    @Test
    void administratorAlwaysResolvesAll() {
        CurrentUserContext context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(1L);
        when(context.isAdministrator()).thenReturn(true);
        DataScopeService service = new DataScopeService(context, mock(RoleDataScopeMapper.class),
                mock(RoleDataScopeOrgMapper.class),
                new sm.domain.sys.base.org.service.OrgReferenceService(mock(OrgMapper.class)));

        var scope = service.resolve("test.document", "VIEW");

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
        when(mapper.selectEffectiveRules(10L, 20L, "test.document", "VIEW"))
                .thenReturn(List.of(orgRule, selfRule));
        DataScopeService service = new DataScopeService(context, mapper,
                mock(RoleDataScopeOrgMapper.class),
                new sm.domain.sys.base.org.service.OrgReferenceService(mock(OrgMapper.class)));

        var scope = service.resolve("test.document", "VIEW");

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
        when(organizations.findAll()).thenReturn(List.of(
                new OrgReference(21L, 20L, "D", "子部门", "P/D", "上级/子部门", "DEPARTMENT", true, false)));
        when(rules.selectEffectiveRules(10L, 20L, "test.document", "VIEW"))
                .thenReturn(List.of(rule(1L, "ORG_AND_CHILDREN"), rule(2L, "CUSTOM_ORGS"), rule(3L, "ALL")))
                .thenReturn(List.of(rule(1L, "ORG_AND_CHILDREN"), rule(2L, "ORG_AND_CHILDREN"), rule(3L, "SELF")));
        var service = new DataScopeService(context, rules, custom, organizations);
        assertTrue(service.resolve("test.document", "VIEW").all());
        verifyNoInteractions(organizations, custom);
        var scope = service.resolve("test.document", "VIEW");
        assertEquals(java.util.Set.of(20L, 21L), scope.orgIds());
        assertTrue(scope.selfIncluded());
        verify(organizations).findAll();
        verifyNoInteractions(custom);
    }

    private RoleDataScopeEntity rule(Long id, String type) {
        RoleDataScopeEntity rule = new RoleDataScopeEntity();
        rule.setId(id);
        rule.setScopeType(type);
        return rule;
    }
}
