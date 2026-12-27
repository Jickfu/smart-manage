package sm.domain.sys.base.fileartifact.service;

import java.time.LocalDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.fileartifact.mapper.FileArtifactMapper;
import sm.domain.sys.base.fileartifact.model.entity.FileArtifactEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.storage.FileStorageServiceFactory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** 使用真实乐观锁和表约束，检查下载声明与状态一起落库。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class FileArtifactLifecyclePostgresTests {
    private static final long ARTIFACT_ID = 9200051001L;
    private final sm.test.PostgresWriteFixture database = new sm.test.PostgresWriteFixture(FileArtifactMapper.class);
    private FileArtifactMapper mapper;
    private FileArtifactTxService service;

    @BeforeEach
    void setUp() throws Exception {
        mapper = database.session().getMapper(FileArtifactMapper.class);
        service = new FileArtifactTxService(mapper, new FileArtifactWriter(mapper));
    }

    @Test
    void cleanupKeepsTransferWindowsAndRejectsOuterTransaction() {
        var storage = mock(FileStorageServiceFactory.class);
        var cleanup = new FileArtifactService(mapper, service, storage, mock(CurrentOperatorProvider.class));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            LocalDateTime cutoff = LocalDateTime.now();
            database.jdbc.update("""
                INSERT INTO t_sys_file_artifact(id,purpose,owner_user_id,original_name,storage_type,object_key,
                    mime_type,file_size,status,expires_at,update_time,download_claim_token,download_claimed_at)
                SELECT ? + num,'DATA_EXCHANGE',1,'example','LOCAL','test/cleanup/' || num,'text/plain',1,
                       CASE WHEN num = 1 THEN 'ACTIVE' WHEN num <= 3 THEN 'PENDING_DELETE' ELSE 'DOWNLOADING' END,
                       ?, CASE WHEN num = 2 THEN ? ELSE ? END,
                       CASE WHEN num >= 4 THEN 'claimed' END,
                       CASE WHEN num = 4 THEN ? WHEN num = 5 THEN ? END
                FROM generate_series(1,5) AS num
                """, ARTIFACT_ID, cutoff.minusDays(1), cutoff.minusMinutes(15), cutoff, cutoff.minusHours(2), cutoff);
            var first = mapper.selectCleanupBatch(cutoff, cutoff.minusMinutes(10), cutoff.minusHours(1), ARTIFACT_ID, 2);
            assertThat(first).extracting(FileArtifactEntity::getId).containsExactly(ARTIFACT_ID + 1, ARTIFACT_ID + 2);
            var next = mapper.selectCleanupBatch(cutoff, cutoff.minusMinutes(10), cutoff.minusHours(1), first.getLast().getId(), 2);
            assertThat(next).extracting(FileArtifactEntity::getId).containsExactly(ARTIFACT_ID + 4);

            var failure = assertThrows(BizException.class, cleanup::cleanupExpiredAndPending);
            assertThat(failure.getCode()).isEqualTo(ResultEnum.DATA_CONFLICT.getCode());
            verifyNoInteractions(storage);
        });
    }

    @Test
    void onlyCurrentClaimCanReleaseOrComplete() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            database.jdbc.update("""
                INSERT INTO t_sys_file_artifact(id,purpose,owner_user_id,original_name,storage_type,object_key,
                    mime_type,file_size,status,expires_at,max_downloads)
                VALUES (?,'DATA_EXCHANGE',1,'example','LOCAL','test/claim','text/plain',1,'ACTIVE',now()+interval '1 day',2)
                """, ARTIFACT_ID);
            var first = service.claim(ARTIFACT_ID, 1L, "first");
            service.release(first);
            assertReleased("ACTIVE", 0);
            var second = service.claim(ARTIFACT_ID, 1L, "second");
            assertThrows(BizException.class, () -> service.complete(first));
            service.complete(second);
            assertReleased("ACTIVE", 1);
            var abandoned = service.claim(ARTIFACT_ID, 1L, "abandoned");
            service.releaseStaleClaim(abandoned.artifact());
            assertReleased("ACTIVE", 1);
            var last = service.claim(ARTIFACT_ID, 1L, "last");
            assertThrows(BizException.class, () -> service.releaseStaleClaim(abandoned.artifact()));
            service.complete(last);
            assertReleased("PENDING_DELETE", 2);
        });
    }

    private void assertReleased(String expectedStatus, int expectedCount) {
        assertThat(database.jdbc.queryForObject("""
            SELECT count(*) FROM t_sys_file_artifact WHERE id=? AND status=? AND download_count=?
              AND download_claim_token IS NULL AND download_claimed_at IS NULL
            """, Integer.class, ARTIFACT_ID, expectedStatus, expectedCount)).isOne();
    }
}
