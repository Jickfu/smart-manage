package sm.system.util;

import java.sql.Connection;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TransactionUtilTests {
    private final DataSource dataSource = mock(DataSource.class);
    private final Connection connection = mock(Connection.class);
    private final TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

    @Test
    void afterCommitRunsImmediatelyOutsideTransactions() {
        var action = mock(Runnable.class);
        TransactionUtil.afterCommit(action);
        verify(action).run();
        verifyNoInteractions(dataSource);
    }

    @Test
    void runsOnlyAfterSuccessfulCommitAndNeverOnRollback() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        var action = mock(Runnable.class);
        transaction.executeWithoutResult(status -> {
            TransactionUtil.afterCommit(action);
            status.setRollbackOnly();
        });
        verify(connection).rollback();
        verifyNoInteractions(action);
        transaction.executeWithoutResult(status -> {
            TransactionUtil.afterCommit(action);
            verifyNoInteractions(action);
        });
        var sequence = inOrder(connection, action);
        sequence.verify(connection).commit();
        sequence.verify(action).run();
    }

    @Test
    void postCommitFailureDoesNotRollbackAnAlreadyCommittedWrite() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> TransactionUtil.afterCommit(() -> {
            throw new IllegalStateException("同步任务失败");
        })));
        verify(connection).commit();
        verify(connection, never()).rollback();
    }
}
