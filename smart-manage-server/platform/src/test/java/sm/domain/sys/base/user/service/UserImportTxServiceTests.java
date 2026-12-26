package sm.domain.sys.base.user.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.FileArtifactRegistrar;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.user.mapper.UserImportReceiptMapper;
import sm.domain.sys.base.user.model.entity.UserImportReceiptEntity;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserImportTxServiceTests {
    @Test
    void shouldCoordinateUserWriterAndArtifactRegistrarAsOneTransactionUnit() {
        UserWriter userWriter = mock(UserWriter.class);
        var receipts = mock(UserImportReceiptMapper.class);
        var jsonMapper = JsonMapper.builder().build();
        var receipt = new UserImportReceiptEntity();
        receipt.setResultJson(jsonMapper.writeValueAsString(new UserImportResultVO(true, List.of(), 2, 0, 0,
                List.of(), List.of(), List.of(), null)));
        when(receipts.lock("request")).thenReturn(receipt);
        when(receipts.updateById(receipt)).thenReturn(1);
        FileArtifactRegistrar registrar = mock(FileArtifactRegistrar.class);
        UserImportTxService service = new UserImportTxService(userWriter, registrar, receipts, jsonMapper);
        UserSaveForm form = new UserSaveForm();
        PreparedFileArtifact prepared = mock(PreparedFileArtifact.class);
        FileArtifactReference reference = new FileArtifactReference(10L, "credential.xlsx",
                LocalDateTime.now().plusHours(1));
        when(userWriter.saveBatch(List.of(form), Map.of())).thenReturn(List.of(1L));
        when(registrar.registerPrepared(prepared)).thenReturn(reference);

        UserImportTxService.BatchCommitResult result = service.commitBatch(List.of(form), prepared, "request", "第2行", Map.of());

        assertThat(result.savedIds()).containsExactly(1L);
        assertThat(result.credentialFile()).isEqualTo(reference);
        verify(userWriter).saveBatch(List.of(form), Map.of());
        verify(registrar).registerPrepared(prepared);
        var partial = service.inspectCommit("request");
        assertThat(partial.pending()).isTrue();
        assertThat(partial.success()).isOne();
        assertThat(partial.committedRows()).containsExactly("第2行");
        assertThat(partial.credentialFiles()).containsExactly(reference);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.commitBatch(List.of(form), prepared, "request", "第2行", Map.of()))
                .hasMessageContaining("已处理");
        receipt.setUpdateTime(LocalDateTime.now().minusHours(1));
        var stopped = service.finishInterrupted("request");
        assertThat(stopped.pending()).isFalse();
        assertThat(stopped.failed()).isOne();
        assertThat(stopped.credentialFiles()).containsExactly(reference);
        verify(userWriter).saveBatch(List.of(form), Map.of());
    }
}
