package sm.domain.sys.development.billdesign.service;

import java.util.function.LongSupplier;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import sm.domain.sys.development.billdesign.model.form.BillSaveForm;
import sm.system.json.CommandFingerprint;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 请求锁、写入和回执共享入口事务。新单即使更换保存或提交操作，也只能创建一次。 */
@Component
@RequiredArgsConstructor
class BillWriteRequests {
    private final JdbcTemplate jdbc;
    private final BillTableStore tables;

    private record Command(boolean submit, BillSaveForm form) {
    }

    private record Receipt(String key, long id, String digest) {
    }

    long execute(BillRuntimeReader.Access access, BillSaveForm form, boolean submit, LongSupplier write) {
        check(Long.valueOf(access.orgId()).equals(form.expectedOrgId()), "当前组织已切换，请重新打开单据");
        boolean approval = submit && access.model().workflowEnabled();
        if (form.requestId() != null && (form.id() == null || approval)) {
            jdbc.queryForObject("SELECT 1 FROM pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(?, 731905))", Integer.class, form.requestId().toString());
        }
        if (form.id() != null || form.requestId() == null) {
            check(form.id() != null || access.model().numbering() == null, "自动编号新增缺少请求标识");
            return write.getAsLong();
        }
        var digest = CommandFingerprint.of(new Command(submit, form));
        var rows = jdbc.query("""
                SELECT object_key,bill_id,digest FROM t_sys_bill_create_receipt
                WHERE org_id=? AND create_user=? AND request_id=?
                """, (row, index) -> new Receipt(row.getString(1), row.getLong(2), row.getString(3)), access.orgId(), access.userId(), form.requestId());
        if (!rows.isEmpty()) {
            var receipt = rows.getFirst();
            check(receipt.key().equals(form.objectKey()) && digest.equals(receipt.digest()), "同一新增请求不能改变操作或单据内容，请返回列表核对已保存的单据");
            tables.requireWriteAccess(access.model(), access.orgId(), access.userId(), receipt.id(), submit);
            return receipt.id();
        }
        long id = write.getAsLong();
        jdbc.update("""
                INSERT INTO t_sys_bill_create_receipt(org_id,create_user,request_id,object_key,bill_id,digest)
                VALUES(?,?,?,?,?,?)
                """, access.orgId(), access.userId(), form.requestId(), form.objectKey(), id, digest);
        return id;
    }
}
