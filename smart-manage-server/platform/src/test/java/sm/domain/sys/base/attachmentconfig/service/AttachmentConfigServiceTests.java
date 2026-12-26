package sm.domain.sys.base.attachmentconfig.service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.attachmentconfig.mapper.AttachmentConfigMapper;
import sm.domain.sys.base.attachmentconfig.model.form.AttachmentConfigSaveForm;
import sm.system.exception.BizException;
import sm.system.resource.AttachmentUploadPolicy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AttachmentConfigServiceTests {
    private final AttachmentConfigTxService txService = mock(AttachmentConfigTxService.class);
    private final AttachmentConfigService service = new AttachmentConfigService(mock(AttachmentConfigMapper.class), txService);

    @Test
    void normalizedListsIncludeSeparatorsAndAcceptTheColumnLimit() {
        var form = validForm();
        var extensions = new ArrayList<>(IntStream.range(0, 125).mapToObj(index -> "%015d".formatted(index)).toList());
        extensions.set(0, " ABCDEFGHIJKLMNOP ");
        form.setAllowedExtensions(extensions);
        form.setAllowedMimeTypes(List.of("TEXT/" + "A".repeat(195)));
        service.save(form);
        var policy = ArgumentCaptor.forClass(AttachmentUploadPolicy.class);
        verify(txService).save(eq(form), policy.capture());
        assertThat(String.join(",", policy.getValue().allowedExtensions())).hasSize(2000).startsWith("abcdefghijklmnop,");
        assertThat(policy.getValue().allowedMimeTypes()).containsExactly("text/" + "a".repeat(195));
        extensions.add("pdf");
        assertThrows(BizException.class, () -> service.save(form));
    }

    @Test
    void rejectsInvalidOrDuplicateRowsAndOversizedMimeBeforeWriting() {
        var form = validForm();
        form.setAllowedExtensions(List.of("pdf", " PDF "));
        assertThrows(BizException.class, () -> service.save(form));
        form.setAllowedExtensions(List.of("a".repeat(17)));
        assertThrows(BizException.class, () -> service.save(form));
        form.setAllowedExtensions(List.of("txt"));
        form.setAllowedMimeTypes(List.of("text/" + "a".repeat(196)));
        assertThrows(BizException.class, () -> service.save(form));
        form.setAllowedMimeTypes(IntStream.range(0, 11).mapToObj(index -> "text/" + "a".repeat(185) + index).toList());
        assertThrows(BizException.class, () -> service.save(form));
        verifyNoInteractions(txService);
    }

    private AttachmentConfigSaveForm validForm() {
        var form = new AttachmentConfigSaveForm();
        form.setMaxUploadBytes(1024L);
        form.setTempExpireHours(24);
        form.setAllowedExtensions(List.of("txt"));
        form.setAllowedMimeTypes(List.of("text/plain"));
        return form;
    }
}
