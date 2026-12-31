package sm.domain.sys.base.numberrule.service;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.numberrule.contract.NumberRuleKeys;
import sm.domain.sys.base.numberrule.contract.model.NumberReferenceDefinition;
import sm.domain.sys.base.numberrule.contract.model.NumberScopeType;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDefaultForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleStatusForm;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class NumberRuleLockPostgresTests {
    private static final long ID = -945920002L;
    private final PostgresWriteFixture database = new PostgresWriteFixture(NumberReferenceMapper.class,
            NumberRuleMapper.class, NumberRuleSegmentMapper.class);

    @AfterEach
    void cleanUp() {
        // 默认规则和编号引用互相引用，先解除默认关系才能按外键顺序清理。
        database.jdbc.update("UPDATE t_sys_number_reference SET default_rule_key=NULL WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_basic_data_category WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_number_rule_segment WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_number_rule WHERE id=?", ID);
        database.jdbc.update("DELETE FROM t_sys_number_reference WHERE id=?", ID);
    }

    @Test
    void disablingWaitsForPendingDefaultAndRechecksUsage() throws Exception {
        var service = createRule();
        database.verifyContention(() -> service.setDefault(new NumberRuleDefaultForm(ID, 0, 0)),
                () -> assertThrows(BizException.class, () -> service.updateEnabled(List.of(new NumberRuleStatusForm.Item(ID, 0)), false)));
        assertEquals("test-rule", database.jdbc.queryForObject("""
                SELECT reference.default_rule_key FROM t_sys_number_reference reference
                JOIN t_sys_number_rule rule ON reference.default_rule_key=rule.rule_key
                WHERE reference.id=? AND rule.enabled
                """, String.class, ID));
    }

    @Test
    void ruleValidationReadsOnlyMatchingAutomaticCategoryNumbers() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml");
        var mapper = session.getMapper(NumberRuleMapper.class);
        database.jdbc.update("""
            INSERT INTO t_sys_basic_data_category(id,number,name,domain_id,number_mode,number_rule_key)
            SELECT ?,'test/path','路径分类',id,'MANUAL',? FROM t_sys_domain ORDER BY id LIMIT 1
            """, ID, NumberRuleKeys.BASIC_DATA_ITEM);
        var keys = Set.of(NumberRuleKeys.BASIC_DATA_ITEM);
        var category = new NumberRuleMapper.CategoryNumber(NumberRuleKeys.BASIC_DATA_ITEM, "test/path");
        assertFalse(mapper.selectAutomaticCategoryNumbers(keys).contains(category));
        database.jdbc.update("UPDATE t_sys_basic_data_category SET number_mode='AUTO_LOCKED' WHERE id=?", ID);
        assertTrue(mapper.selectAutomaticCategoryNumbers(keys).contains(category));
        assertTrue(mapper.selectAutomaticCategoryNumbers(Set.of("different-rule")).isEmpty());
    }

    @Test
    void manualCategoryAllowsDisableButPreventsDeletionBeforeForeignKeyFailure() throws Exception {
        var service = createRule();
        database.jdbc.update("""
            INSERT INTO t_sys_basic_data_category(id,number,name,domain_id,number_mode,number_rule_key)
            SELECT ?,'test-manual','手工分类',id,'MANUAL','test-rule' FROM t_sys_domain ORDER BY id LIMIT 1
            """, ID);
        database.transaction.executeWithoutResult(status -> service.updateEnabled(List.of(new NumberRuleStatusForm.Item(ID, 0)), false));
        Integer version = database.jdbc.queryForObject(
                "SELECT version FROM t_sys_number_rule WHERE id=? AND NOT enabled", Integer.class, ID);
        BizException failure = assertThrows(BizException.class,
                () -> database.transaction.executeWithoutResult(status -> service.delete(ID, version)));
        assertTrue(failure.getMessage().contains("基础资料分类"));
    }

    @Test
    void usageAndReferenceVersionsReflectCommittedChanges() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml");
        var service = createRule(session);
        var mapper = session.getMapper(NumberRuleMapper.class);
        var rule = mapper.selectDetailById(ID);
        assertEquals(0, rule.getReferenceVersion());
        assertFalse(rule.getDefaultRule());
        assertFalse(rule.getHasCounter());
        assertEquals(0, mapper.selectCategoryCounts("test-rule").manual());
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            String number = "A".repeat(57) + "𠀀";
            assertEquals(1, database.jdbc.update("UPDATE t_sys_org SET number=? WHERE id=1", number));
            assertEquals(number.length(), mapper.maxOrganizationNumberLength());
        });
        database.jdbc.update("""
                INSERT INTO t_sys_basic_data_category(id,number,name,domain_id,number_mode,number_rule_key)
                SELECT ?,'manual-case','人工',id,'MANUAL','test-rule' FROM t_sys_domain ORDER BY id LIMIT 1
                """, ID);
        assertEquals(1, mapper.selectCategoryCounts("test-rule").manual());
        assertEquals(0, mapper.selectCategoryCounts("test-rule").automatic());
        var bound = mapper.selectBoundCategories("test-rule").getFirst();
        assertEquals(ID, bound.id());
        assertEquals("MANUAL", bound.numberMode());
        database.transaction.executeWithoutResult(status -> service.setDefault(new NumberRuleDefaultForm(ID, 0, 0)));
        assertThrows(BizException.class, () -> database.transaction.executeWithoutResult(
                status -> service.setDefault(new NumberRuleDefaultForm(ID, 0, 0))));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            mapper.nextValue("test-rule", "test", "NEVER", 1L);
            var changed = mapper.selectDetailById(ID);
            assertEquals(1, changed.getReferenceVersion());
            assertTrue(changed.getDefaultRule());
            assertTrue(changed.getHasCounter());
            assertEquals(2L, changed.getUsageCount());
        });
        assertFalse(mapper.selectDetailById(ID).getHasCounter());
    }

    private NumberRuleTxService createRule() throws Exception {
        return createRule(database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml"));
    }

    private NumberRuleTxService createRule(org.mybatis.spring.SqlSessionTemplate session) {
        database.jdbc.update("""
            INSERT INTO t_sys_number_reference(id,reference_key,feature_id,name)
            SELECT ?,'test.concurrency',id,'测试引用' FROM t_sys_feature ORDER BY id LIMIT 1
            """, ID);
        database.jdbc.update("""
            INSERT INTO t_sys_number_rule(id,rule_key,reference_key,name,pattern,scope_type,reset_period)
            VALUES (?,'test-rule','test.concurrency','测试规则','{seq:4}','CATEGORY','NEVER')
            """, ID);
        database.jdbc.update("""
            INSERT INTO t_sys_number_rule_segment(id,rule_key,sort,segment_type,length)
            VALUES (?,'test-rule',1,'SEQUENCE',4)
            """, ID);
        var registry = new NumberReferenceRegistry(session.getMapper(NumberReferenceMapper.class), List.of(() -> new NumberReferenceDefinition(
                "test.concurrency", "test", Set.of(NumberScopeType.CATEGORY), List.of())));
        return new NumberRuleTxService(session.getMapper(NumberRuleMapper.class),
                session.getMapper(NumberReferenceMapper.class), session.getMapper(NumberRuleSegmentMapper.class), registry);
    }
}
