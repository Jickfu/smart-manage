package sm.domain.sys.openapi.management.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.basicdata.openapi.BasicDataOpenApiContributor;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.form.OpenApiApplicationSaveForm;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperationRegistry;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class OpenApiApplicationOverviewPostgresTests {
    private static final long ID = -945920114L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(OpenApiApplicationMapper.class,
            OpenApiCredentialMapper.class, OpenApiReleaseMapper.class, OpenApiGrantMapper.class);
    private final UserAssignmentReader assignments = mock(UserAssignmentReader.class);
    private OpenApiTxService tx;
    private OpenApiApplicationOverviewService overview;
    private OpenApiOrgImpactService impact;
    private OpenApiGrantMapper grantMapper;
    private Long releaseId;
    private String operationKey;

    @BeforeEach
    void initialize() throws Exception {
        var session = database.session();
        var applicationMapper = session.getMapper(OpenApiApplicationMapper.class);
        impact = new OpenApiOrgImpactService(applicationMapper);
        var credentialMapper = session.getMapper(OpenApiCredentialMapper.class);
        var releaseMapper = session.getMapper(OpenApiReleaseMapper.class);
        grantMapper = session.getMapper(OpenApiGrantMapper.class);
        operationKey = BasicDataOpenApiContributor.OPERATION_KEY;
        releaseId = database.jdbc.queryForObject("SELECT id FROM t_sys_openapi_release WHERE operation_key=?", Long.class, operationKey);
        var registry = new OpenApiOperationRegistry(List.of(new BasicDataOpenApiContributor(null, null, null)));
        var users = mock(UserReferenceReader.class);
        var orgs = mock(OrgReferenceReader.class);
        var user = new UserReference(1L, "PROXY", "测试用户", "proxy", null, true);
        when(users.requireEnabled(1L)).thenReturn(user);
        when(users.findByIds(List.of(1L))).thenReturn(Map.of(1L, user));
        when(orgs.findByIds(List.of(1L))).thenReturn(Map.of(1L, new OrgReference(1L, null, "ORG", "组织",
                "ORG", "组织", "COMPANY", true, false)));
        var context = mock(CurrentUserContext.class);
        when(context.getUserId()).thenReturn(1L);
        tx = new OpenApiTxService(applicationMapper, credentialMapper, grantMapper, releaseMapper,
                users, assignments, orgs, null, context, registry);
        overview = new OpenApiApplicationOverviewService(credentialMapper, grantMapper, releaseMapper,
                registry, users, orgs, assignments, tx);
    }

    @Test
    void onlyEnabledApplicationsUsingTheSelectedProxyOrganizationContributeToImpact() {
        var selected = List.of(1L);
        var initial = impact.countReferences(selected);
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createApplication();
            assertEquals((initial.isEmpty() ? 0 : initial.getFirst().count()) + 1,
                    impact.countReferences(selected).getFirst().count());
            assertTrue(impact.countReferences(List.of(-1L)).isEmpty());
            tx.enableApplication(ID, 0, false);
            assertEquals(initial, impact.countReferences(selected));
        });
    }

    private void createApplication() {
        database.jdbc.update("""
                INSERT INTO t_sys_openapi_application(id,number,name,proxy_user_id,proxy_org_id,encryption_algorithm,enabled)
                VALUES (?,'overview-app','接入测试',1,1,'NONE',true)
                """, ID);
    }

    private OpenApiApplicationSaveForm form(String number, int version, List<String> grants) {
        return new OpenApiApplicationSaveForm(ID, version, number, "修改说明", 1L, 1L, "HMAC_SHA256",
                "NONE", "DISABLED", null, null, grants);
    }

    @Test
    void preservesExistingGrantsAndChecksRegistrationForNewGrantsAndPublication() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createApplication();
            assertThrows(BizException.class, () -> tx.saveApplication(form("renamed", 0, List.of())));
            tx.saveApplication(form("overview-app", 0, List.of(operationKey)));
            Long grantId = database.jdbc.queryForObject("SELECT id FROM t_sys_openapi_grant WHERE application_id=?", Long.class, ID);
            assertEquals(ID, grantMapper.selectApplications(operationKey).getFirst().id());
            assertEquals("MATCHED", overview.grants(ID).getFirst().registrationStatus());
            assertEquals(1, overview.assembleOverviews(List.of(ID)).get(ID).availableCount());

            database.jdbc.update("UPDATE t_sys_openapi_release SET path='/openapi/changed' WHERE id=?", releaseId);
            tx.saveApplication(form("overview-app", 1, List.of(operationKey)));
            assertEquals(grantId, database.jdbc.queryForObject("SELECT id FROM t_sys_openapi_grant WHERE application_id=?", Long.class, ID));
            assertEquals("MISMATCH", overview.grants(ID).getFirst().registrationStatus());
            assertEquals(0, overview.assembleOverviews(List.of(ID)).get(ID).availableCount());
            tx.updateReleaseStatus(releaseId, 0, "OFFLINE");
            assertThrows(BizException.class, () -> tx.updateReleaseStatus(releaseId, 1, "PUBLISHED"));
            tx.saveApplication(form("overview-app", 2, List.of()));
            assertTrue(grantMapper.selectApplications(operationKey).isEmpty());
            assertThrows(BizException.class, () -> tx.saveApplication(form("overview-app", 3, List.of(operationKey))));
        });
    }

    @Test
    void validityAndExpiryWarningsExcludeDisabledAndExpiredCredentialsWithoutLosingLastUse() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            createApplication();
            assertEquals(0, overview.assembleOverviews(List.of(ID)).get(ID).validCount());
            LocalDateTime used = LocalDateTime.of(2026, 1, 1, 2, 3);
            database.jdbc.update("""
                    INSERT INTO t_sys_openapi_credential
                    (id, application_id, key_id, name, enabled, encryption_algorithm, signing_secret_cipher, expires_at, last_used_at)
                    VALUES (-945920115, ?, 'overview-1', '长期', true, 'NONE', 'sample', null, null),
                           (-945920116, ?, 'overview-2', '已过期', true, 'NONE', 'sample', now() - interval '1 day', null),
                           (-945920117, ?, 'overview-3', '临期', true, 'NONE', 'sample', now() + interval '3 days', null),
                           (-945920118, ?, 'overview-4', '已停用', false, 'NONE', 'sample', now() + interval '2 days', ?)
                    """, ID, ID, ID, ID, used);
            var summary = overview.assembleOverviews(List.of(ID)).get(ID);
            assertEquals(2, summary.validCount());
            assertEquals(1, summary.expiringCount());
            assertEquals(used, summary.lastUsedAt());
            doThrow(new BizException(ResultEnum.PARAM_ERROR)).when(assignments).requireAssignment(1L, 1L);
            var checks = overview.check(ID);
            assertEquals(6, checks.size());
            assertFalse(checks.stream().filter(item -> item.label().equals("任职关系")).findFirst().orElseThrow().passed());
            assertTrue(checks.stream().anyMatch(item -> item.label().equals("访问凭据") && item.passed() && item.warning()));
            assertTrue(checks.stream().anyMatch(item -> item.label().equals("API 授权") && !item.passed()));
        });
    }
}
