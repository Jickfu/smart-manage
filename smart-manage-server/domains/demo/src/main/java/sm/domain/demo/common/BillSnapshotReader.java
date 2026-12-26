package sm.domain.demo.common;

import java.util.function.Supplier;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** 分次读取主单、明细和附件时共享一个数据库快照，避免拼接并发保存前后的数据。 */
@Component
public final class BillSnapshotReader {
    private final TransactionTemplate transaction;

    public BillSnapshotReader(PlatformTransactionManager manager) {
        transaction = new TransactionTemplate(manager);
        transaction.setReadOnly(true);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public <Result> Result read(Supplier<Result> query) {
        return transaction.execute(status -> query.get());
    }
}
