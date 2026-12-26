package sm.domain.sys.base.user.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.base.fileartifact.contract.FileArtifactReference;
import sm.domain.sys.base.fileartifact.contract.FileArtifactRegistrar;
import sm.domain.sys.base.fileartifact.contract.PreparedFileArtifact;
import sm.domain.sys.base.user.mapper.UserImportReceiptMapper;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.user.model.vo.UserImportResultVO;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class UserImportReceiptPostgresTests {
    private final PostgresWriteFixture database = new PostgresWriteFixture(UserImportReceiptMapper.class);

    @Test
    void requestClaimIsExclusiveAndTheCheckpointRollsBackWithTheBatch() throws Exception {
        var receipts = database.session().getMapper(UserImportReceiptMapper.class);
        var writer = mock(UserWriter.class);
        var registrar = mock(FileArtifactRegistrar.class);
        var service = new UserImportTxService(writer, registrar, receipts, JsonMapper.builder().build());
        var requestId = UUID.randomUUID().toString();
        var forms = List.of(new UserSaveForm());
        var prepared = mock(PreparedFileArtifact.class);
        var file = new FileArtifactReference(100L, "初始密码.xlsx", LocalDateTime.now().plusHours(1));
        when(writer.saveBatch(forms, Map.of())).thenReturn(List.of(10L));
        when(registrar.registerPrepared(prepared)).thenReturn(file);
        try {
            database.verifyContention(
                    () -> assertThat(service.reserve(requestId, 1L, "digest", 2, List.of())).isTrue(),
                    () -> assertThat(service.reserve(requestId, 1L, "digest", 2, List.of())).isFalse());

            database.transaction.executeWithoutResult(status -> {
                service.commitBatch(forms, prepared, requestId, "第2行", Map.of());
                assertThat(service.inspectCommit(requestId).success()).isOne();
                status.setRollbackOnly();
            });
            database.transaction.executeWithoutResult(status -> {
                assertThat(service.inspectCommit(requestId).credentialFiles()).isEmpty();
                service.commitBatch(forms, prepared, requestId, "第2行", Map.of());
            });

            var snapshot = database.transaction.execute(status -> service.inspectCommit(requestId));
            assertThat(snapshot.success()).isOne();
            assertThat(snapshot.credentialFiles()).containsExactly(file);
            assertThat(snapshot.committedRows()).containsExactly("第2行");
            var result = new UserImportResultVO(false, snapshot.committedRows(), 2, 1, 1,
                    List.of("第3行写入失败"), List.of(), snapshot.credentialFiles(), null);
            database.transaction.executeWithoutResult(status -> service.finish(requestId, result));
            var finished = database.transaction.execute(status -> service.inspectCommit(requestId));
            assertThat(finished).isEqualTo(result);
            assertThat(receipts.find(requestId).getVersion()).isEqualTo(2);
            database.jdbc.update("UPDATE t_sys_user_import_receipt SET update_time=localtimestamp - interval '25 hours' WHERE request_id = ?", requestId);
            database.transaction.executeWithoutResult(status -> service.summarizeExpired());
            var summarized = database.transaction.execute(status -> service.inspectCommit(requestId));
            assertThat(summarized.success()).isOne();
            assertThat(summarized.failed()).isOne();
            assertThat(summarized.credentialFiles()).isEmpty();
            assertThat(summarized.committedRows()).isEmpty();
            assertThat(receipts.find(requestId).getSummarized()).isTrue();
            assertThat(service.reserve(requestId, 1L, "digest", 2, List.of())).isFalse();
            assertThatThrownBy(() -> database.transaction.executeWithoutResult(
                    status -> service.commitBatch(forms, prepared, requestId, "第3行", Map.of()))).isInstanceOf(BizException.class);
        } finally {
            database.jdbc.update("DELETE FROM t_sys_user_import_receipt WHERE request_id = ?", requestId);
        }
    }
}
