package sm.domain.sys.base.fileconfig.service;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.fileconfig.mapper.FileConfigMapper;
import sm.domain.sys.base.fileconfig.model.entity.FileConfigEntity;
import sm.domain.sys.base.fileconfig.model.form.FileConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.security.crypto.Sm4Cipher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FileConfigTxServiceTests {

    private final FileConfigMapper mapper = mock(FileConfigMapper.class);
    private final FileConfigTxService txService = new FileConfigTxService(mapper, mock(Sm4Cipher.class));

    @Test
    void passwordRotationPreservesSpacesAndBlankDraftKeepsTheExistingSecret() {
        var cipher = mock(Sm4Cipher.class);
        var service = new FileConfigTxService(mapper, cipher);
        var entity = new FileConfigEntity();
        entity.setId(1L);
        entity.setStorageType("FTP");
        entity.setFtpHost("example.invalid");
        entity.setFtpPasswordCipher("existing");
        entity.setVersion(4);
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.updateById(entity)).thenReturn(1);
        var form = new FileConfigSaveForm();
        form.setId(1L);
        form.setVersion(4);
        form.setStorageType("FTP");
        form.setFtpHost(entity.getFtpHost());
        form.setFtpPort(21);
        form.setFtpPassword(" ");
        service.save(form);
        assertEquals("existing", entity.getFtpPasswordCipher());
        form.setFtpPassword(" keep spaces ");
        when(cipher.encrypt(" keep spaces ")).thenReturn("replacement");
        service.save(form);
        assertEquals("replacement", entity.getFtpPasswordCipher());
        form.setFtpPort(2121);
        when(mapper.existsStoredObject()).thenReturn(true);
        assertThrows(BizException.class, () -> service.save(form));
    }

    @Test
    void loginDirectoryAndRelativePathsRequireTheSameFtpAccountWhileFilesExist() {
        for (String directory : java.util.List.of("", "files", "nested/files")) {
            var entity = new FileConfigEntity();
            entity.setId(1L);
            entity.setVersion(2);
            entity.setStorageType("FTP");
            entity.setFtpHost("example.invalid");
            entity.setFtpUsername("original");
            entity.setFtpDir(directory);
            when(mapper.selectForUpdate(1L)).thenReturn(entity);
            when(mapper.existsStoredObject()).thenReturn(true);
            var form = new FileConfigSaveForm();
            form.setId(1L);
            form.setVersion(2);
            form.setStorageType("FTP");
            form.setFtpHost(entity.getFtpHost());
            form.setFtpDir(directory);
            form.setFtpUsername("changed");
            assertThrows(BizException.class, () -> txService.save(form));
        }
    }

    @Test
    void rejectsStaleVersion() {
        FileConfigEntity entity = new FileConfigEntity();
        entity.setId(1L);
        entity.setVersion(2);
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        FileConfigSaveForm form = new FileConfigSaveForm();
        form.setId(1L);
        form.setVersion(1);

        assertThrows(BizException.class, () -> txService.save(form));
    }

    @Test
    void ignoresInactiveFieldsForS3AndFtpButStillProtectsTheCurrentLocation() {
        for (String type : java.util.List.of("S3", "FTP")) {
            var entity = new FileConfigEntity();
            entity.setId(1L);
            entity.setStorageType(type);
            entity.setLocalDir("./prior-directory");
            entity.setS3Bucket("original");
            entity.setS3Endpoint("https://example.invalid");
            entity.setFtpHost("example.invalid");
            entity.setFtpDir("/files");
            entity.setVersion(4);
            when(mapper.selectForUpdate(1L)).thenReturn(entity);
            when(mapper.existsStoredObject()).thenReturn(true);
            when(mapper.updateById(entity)).thenReturn(1);
            var form = new FileConfigSaveForm();
            form.setId(1L);
            form.setVersion(4);
            form.setStorageType(type);
            if ("S3".equals(type)) {
                form.setS3Endpoint(entity.getS3Endpoint());
                form.setS3Bucket(entity.getS3Bucket());
                form.setS3AccessKey("changed");
            } else {
                form.setFtpHost(entity.getFtpHost());
                form.setFtpDir(entity.getFtpDir());
                form.setFtpUsername("changed");
            }
            assertEquals(1L, txService.save(form));
            form.setS3Bucket("moved");
            form.setFtpDir("moved");
            assertThrows(BizException.class, () -> txService.save(form));
        }
    }

    @Test
    void cannotMoveStorageWhenOnlyUnreleasedFilesRemain() {
        var entity = new FileConfigEntity();
        entity.setId(1L);
        entity.setStorageType("LOCAL");
        entity.setLocalDir("./old");
        entity.setVersion(2);
        when(mapper.selectForUpdate(1L)).thenReturn(entity);
        when(mapper.existsStoredObject()).thenReturn(true);
        var form = new FileConfigSaveForm();
        form.setId(1L);
        form.setVersion(2);
        form.setStorageType("LOCAL");
        form.setLocalDir("./new");

        assertThrows(BizException.class, () -> txService.save(form));

        verify(mapper, never()).updateById(entity);
    }

    @Test
    void rejectsSecondSingletonRecord() {
        when(mapper.selectCount(null)).thenReturn(1L);

        assertThrows(BizException.class, () -> txService.save(new FileConfigSaveForm()));
    }
}
