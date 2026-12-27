package sm.domain.sys.openapi.management.service;

import java.util.Base64;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.Test;

import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.openapi.management.mapper.OpenApiApplicationMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiCredentialMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiGrantMapper;
import sm.domain.sys.openapi.management.mapper.OpenApiReleaseMapper;
import sm.domain.sys.openapi.management.model.entity.OpenApiApplicationEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiCredentialEntity;
import sm.domain.sys.openapi.management.model.entity.OpenApiReleaseEntity;
import sm.system.exception.BizException;
import sm.system.openapi.OpenApiOperation;
import sm.system.security.crypto.Sm4Cipher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpenApiRuntimeAccessServiceTests {

    @Test
    void requiresPublishedCodeAndVersionBeforeGrantsUsingOnlyRuntimeMetadata() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "openapi-runtime"), OpenApiReleaseEntity.class);
        var mapper = mock(OpenApiReleaseMapper.class);
        var grants = mock(OpenApiGrantMapper.class);
        var release = new OpenApiReleaseEntity();
        release.setStatus("PUBLISHED");
        release.setOperationKey("test.query");
        release.setApiNumber("test");
        release.setApiVersion("v1");
        release.setHttpMethod("POST");
        release.setPath("/openapi/test");
        when(mapper.selectOne(any())).thenAnswer(invocation -> {
            LambdaQueryWrapper<OpenApiReleaseEntity> wrapper = invocation.getArgument(0);
            assertThat(wrapper.getSqlSelect()).contains("status", "operation_key", "api_number", "api_version", "http_method", "path")
                    .doesNotContain("schema", "example", "documentation");
            return release;
        });
        var service = new OpenApiRuntimeAccessService(mock(OpenApiCredentialMapper.class),
                mock(OpenApiApplicationMapper.class), mapper, grants, mock(UserReferenceReader.class),
                mock(UserAssignmentReader.class), mock(OrgReferenceReader.class), mock(Sm4Cipher.class), mock(OpenApiTxService.class));
        var operation = new OpenApiOperation("test.query", "changed", "v2", "测试", "POST", "/openapi/test",
                "sys", "系统管理", "base", "基础平台", "test", "测试");
        var material = new OpenApiRuntimeAccessService.AccessMaterial(10L, "test", 20L, null, 30L,
                "NONE", "test-key", null, null, null);
        assertThatThrownBy(() -> service.authorizeOperation(material, operation))
                .isInstanceOf(BizException.class).hasMessageContaining("操作未发布");
        verifyNoInteractions(grants);
    }

    @Test
    void rejectsStaleManagementIdentityBeforeEnteringNewProxyContext() {
        OpenApiApplicationMapper applicationMapper = mock(OpenApiApplicationMapper.class);
        OpenApiApplicationEntity application = new OpenApiApplicationEntity();
        application.setId(10L);
        application.setEnabled(true);
        application.setVersion(4);
        when(applicationMapper.selectById(10L)).thenReturn(application);
        OpenApiRuntimeAccessService service = new OpenApiRuntimeAccessService(
                mock(OpenApiCredentialMapper.class), applicationMapper, mock(OpenApiReleaseMapper.class),
                mock(OpenApiGrantMapper.class), mock(UserReferenceReader.class),
                mock(UserAssignmentReader.class), mock(OrgReferenceReader.class), mock(Sm4Cipher.class), mock(OpenApiTxService.class));

        assertThatThrownBy(() -> service.authorizeManagementTest(10L, 3, mock(OpenApiOperation.class)))
                .isInstanceOf(BizException.class)
                .hasMessageContaining("第三方应用已变化");
    }

    @Test
    void unencryptedApplicationOnlyLoadsSigningSecret() {
        OpenApiCredentialMapper credentialMapper = mock(OpenApiCredentialMapper.class);
        OpenApiApplicationMapper applicationMapper = mock(OpenApiApplicationMapper.class);
        Sm4Cipher sm4Helper = mock(Sm4Cipher.class);
        OpenApiCredentialEntity credential = new OpenApiCredentialEntity();
        credential.setApplicationId(10L);
        credential.setKeyId("sm_credential_key");
        credential.setEnabled(true);
        credential.setEncryptionAlgorithm("NONE");
        credential.setSigningSecretCipher("encrypted-signing-secret");
        OpenApiApplicationEntity application = new OpenApiApplicationEntity();
        application.setId(10L);
        application.setNumber("partner");
        application.setEnabled(true);
        application.setEncryptionAlgorithm("NONE");
        application.setIpPolicyMode("DISABLED");
        application.setProxyUserId(20L);
        application.setProxyOrgId(30L);
        byte[] signingSecret = new byte[]{1, 2, 3};
        when(credentialMapper.selectOne(any())).thenReturn(credential);
        when(applicationMapper.selectById(10L)).thenReturn(application);
        when(sm4Helper.decrypt("encrypted-signing-secret"))
                .thenReturn(Base64.getEncoder().encodeToString(signingSecret));
        OpenApiRuntimeAccessService service = new OpenApiRuntimeAccessService(
                credentialMapper, applicationMapper, mock(OpenApiReleaseMapper.class),
                mock(OpenApiGrantMapper.class), mock(UserReferenceReader.class),
                mock(UserAssignmentReader.class), mock(OrgReferenceReader.class), sm4Helper, mock(OpenApiTxService.class));

        OpenApiRuntimeAccessService.AccessMaterial material = service.authenticate("sm_credential_key", "127.0.0.1");

        assertEquals("NONE", material.algorithm());
        assertArrayEquals(signingSecret, material.signingSecret());
        assertNull(material.requestEncryptionKey());
        assertNull(material.responseEncryptionKey());
    }
}
