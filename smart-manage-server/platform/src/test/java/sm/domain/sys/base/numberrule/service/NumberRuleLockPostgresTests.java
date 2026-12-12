package sm.domain.sys.base.numberrule.service;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class NumberRuleLockPostgresTests {
    private static final long ID = -945920002L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(NumberReferenceMapper.class, NumberRuleMapper.class);

    @AfterEach
    void cleanUp() {
        // 默认规则和编号引用互相引用，先解除默认关系才能按外键顺序清理。
        database.jdbc.update("UPDATE t_sys_number_reference SET default_rule_key=NULL WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_number_rule WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_number_reference WHERE id=?", ID);
    }

    @Test
    void disablingWaitsForPendingDefaultAndRechecksUsage() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml");
        var service = new NumberRuleTxService(session.getMapper(NumberRuleMapper.class),
                session.getMapper(NumberReferenceMapper.class), null, null);
        database.jdbc.update("""
            INSERT INTO t_sys_number_reference(id,reference_key,feature_id,name)
            SELECT ?,'test.concurrency',id,'测试引用' FROM t_sys_feature ORDER BY id LIMIT 1
            """, ID);
        database.jdbc.update("""
            INSERT INTO t_sys_number_rule(id,rule_key,reference_key,name,pattern,scope_type,reset_period)
            VALUES (?,'test-rule','test.concurrency','测试规则','{seq:4}','GLOBAL','NEVER')
            """, ID);
        database.verifyContention(() -> service.setDefault(ID),
                () -> assertThrows(BizException.class, () -> service.updateEnabled(List.of(ID), false)));
        assertEquals("test-rule", database.jdbc.queryForObject("""
                SELECT reference.default_rule_key FROM t_sys_number_reference reference
                JOIN t_sys_number_rule rule ON reference.default_rule_key=rule.rule_key
                WHERE reference.id=? AND rule.enabled
                """, String.class, ID));
    }
}
