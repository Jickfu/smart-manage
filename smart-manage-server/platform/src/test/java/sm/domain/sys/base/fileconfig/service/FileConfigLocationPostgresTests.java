package sm.domain.sys.base.fileconfig.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.fileconfig.converter.FileConfigConverterImpl;
import sm.domain.sys.base.fileconfig.mapper.FileConfigMapper;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.crypto.Sm4Cipher;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class FileConfigLocationPostgresTests {
    private static final long ARTIFACT_ID = -974030011L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(FileConfigMapper.class);
    private FileConfigService service;

    @BeforeEach
    void setUp() throws Exception {
        var mapper = database.session("mapper/sys/base/fileconfig/FileConfigMapper.xml").getMapper(FileConfigMapper.class);
        var cipher = mock(Sm4Cipher.class);
        service = new FileConfigService(mapper, new FileConfigTxService(mapper, cipher), cipher, new FileConfigConverterImpl());
    }

    @Test
    void switchWaitsForRegistrationAndChecksNewlyCommittedArtifact() throws Exception {
        var uploaded = service.getFileStorageConfig();
        var form = moveLocalDirectory();
        try {
            database.verifyContention(() -> {
                service.lockUploadLocation(uploaded);
                insertArtifact();
            }, () -> assertEquals(ResultEnum.CONFIG_ERROR.getCode(),
                    assertThrows(BizException.class, () -> service.save(form)).getCode()));
        } finally {
            database.jdbc.update("DELETE FROM t_sys_file_artifact WHERE id = ?", ARTIFACT_ID);
        }
    }

    @Test
    void pendingDeletionBlocksSwitchAndEarlierUploadCannotRegisterAfterSwitch() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var uploaded = service.getFileStorageConfig();
            var form = moveLocalDirectory();
            insertArtifact();
            database.jdbc.update("UPDATE t_sys_file_artifact SET status = 'PENDING_DELETE' WHERE id = ?", ARTIFACT_ID);
            assertThrows(BizException.class, () -> service.save(form));
            database.jdbc.update("UPDATE t_sys_file_artifact SET status = 'DELETED' WHERE id = ?", ARTIFACT_ID);
            assertEquals(form.getId(), service.save(form));
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class,
                    () -> service.lockUploadLocation(uploaded)).getCode());
        });
    }

    @Test
    void ftpPortIsPartOfBothTheSaveGuardAndTheUploadLock() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("UPDATE t_sys_file_config SET storage_type = 'FTP', ftp_host = 'example.invalid', ftp_port = 2121, ftp_dir = NULL, ftp_username = 'tester'");
            var uploaded = service.getFileStorageConfig();
            service.lockUploadLocation(uploaded);
            var detail = service.singleton();
            var form = new FileConfigSaveForm();
            form.setId(detail.getId());
            form.setVersion(detail.getVersion());
            form.setStorageType("FTP");
            form.setFtpHost(uploaded.ftpHost());
            form.setFtpPort(21);
            form.setFtpUsername(uploaded.ftpUsername());
            form.setFtpPassword("temporary-test-value");
            insertArtifact();
            assertEquals(ResultEnum.CONFIG_ERROR.getCode(), assertThrows(BizException.class, () -> service.save(form)).getCode());
            database.jdbc.update("UPDATE t_sys_file_config SET ftp_username = 'other-account'");
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.lockUploadLocation(uploaded)).getCode());
            database.jdbc.update("UPDATE t_sys_file_config SET ftp_port = 21, ftp_username = 'tester'");
            assertEquals(ResultEnum.DATA_CONFLICT.getCode(), assertThrows(BizException.class, () -> service.lockUploadLocation(uploaded)).getCode());
        });
    }

    private FileConfigSaveForm moveLocalDirectory() {
        var detail = service.singleton();
        var form = new FileConfigSaveForm();
        form.setId(detail.getId());
        form.setVersion(detail.getVersion());
        form.setStorageType("LOCAL");
        form.setLocalDir("verify-other-storage");
        return form;
    }

    private void insertArtifact() {
        database.jdbc.update("""
                INSERT INTO t_sys_file_artifact(id, purpose, owner_user_id, original_name, storage_type, object_key,
                        mime_type, file_size, status, expires_at)
                VALUES (?, 'DATA_EXPORT_RESULT', 1, 'example', 'LOCAL', 'test/verify-storage', 'text/plain', 1,
                        'ACTIVE', now() + interval '1 hour')
                """, ARTIFACT_ID);
    }
}
