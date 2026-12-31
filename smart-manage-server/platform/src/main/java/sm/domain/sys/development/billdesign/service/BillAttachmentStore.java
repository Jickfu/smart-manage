package sm.domain.sys.development.billdesign.service;

import java.util.List;
import java.util.Set;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 仅管理整单当前选材及历史引用。文件状态、归属、名称与存储仍由附件模块管理。 */
@Component
@RequiredArgsConstructor
class BillAttachmentStore {
    private final JdbcTemplate jdbc;

    boolean inUse(String key) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT FROM t_sys_bill_attachment WHERE object_key=?)
                    OR EXISTS (SELECT FROM t_sys_bill_attachment_snapshot WHERE object_key=?)
                """, Boolean.class, key, key));
    }

    Set<Long> selected(String key, long id) {
        return Set.copyOf(jdbc.queryForList("""
                SELECT attachment_id FROM t_sys_bill_attachment WHERE object_key=? AND bill_id=?
                """, Long.class, key, id));
    }

    void replace(String key, long id, Set<Long> ids) {
        jdbc.update("DELETE FROM t_sys_bill_attachment WHERE object_key=? AND bill_id=?", key, id);
        if (!ids.isEmpty()) {
            jdbc.batchUpdate("INSERT INTO t_sys_bill_attachment(object_key,bill_id,attachment_id) VALUES (?,?,?)",
                    ids.stream().map(value -> new Object[]{key, id, value}).toList());
        }
    }

    void remove(String key, long id, long fileId) {
        BillChecks.requireContext(key);
        jdbc.update("DELETE FROM t_sys_bill_attachment WHERE object_key=? AND bill_id=? AND attachment_id=?", key, id, fileId);
    }

    void retain(String key, long id, long instanceId, int expected) {
        int count = jdbc.update("""
                INSERT INTO t_sys_bill_attachment_snapshot (object_key,bill_id,attachment_id,instance_id)
                SELECT object_key,bill_id,attachment_id,? FROM t_sys_bill_attachment WHERE object_key=? AND bill_id=?
                """, instanceId, key, id);
        BillChecks.current(count == expected);
    }

    Set<Long> retained(String key, long id) {
        return Set.copyOf(jdbc.queryForList("""
                SELECT DISTINCT attachment_id FROM t_sys_bill_attachment_snapshot WHERE object_key=? AND bill_id=?
                """, Long.class, key, id));
    }

    List<Long> rounds(String key, long id, long fileId) {
        return jdbc.queryForList("""
                SELECT instance_id FROM t_sys_bill_attachment_snapshot WHERE object_key=? AND bill_id=? AND attachment_id=?
                """, Long.class, key, id, fileId);
    }
}
