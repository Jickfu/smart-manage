package sm.domain.sys.base.numberrule.service;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.base.numberrule.contract.NumberPublication.Kind;
import sm.domain.sys.base.numberrule.contract.NumberPublication.Segment;
import sm.domain.sys.base.numberrule.contract.NumberPublication.Target;
import sm.domain.sys.base.numberrule.contract.model.NumberGenerationContext;
import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.form.NumberRuleDefaultForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSaveForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleSegmentForm;
import sm.domain.sys.base.numberrule.model.form.NumberRuleStatusForm;
import sm.system.exception.BizException;
import sm.test.PostgresWriteFixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class NumberPublicationPostgresTests {
    private static final long FEATURE = -945921025L;
    private static final String KEY = "demo/trip_lab/travel";
    private static final Target INITIAL = managed("CCSQ", "ORG");
    private static final LocalDate DATE = LocalDate.of(2026, 12, 31);

    private final PostgresWriteFixture database = new PostgresWriteFixture(NumberReferenceMapper.class,
            NumberRuleMapper.class, NumberRuleSegmentMapper.class);
    private NumberPublicationGateway publisher;
    private NumberGeneratorAccessor generator;
    private NumberRuleTxService operations;
    private NumberRuleMapper rules;

    @BeforeEach
    void setUp() throws Exception {
        var session = database.session("mapper/common/ListSqlQueryMapper.xml", "mapper/sys/base/numberrule/NumberRuleMapper.xml");
        var references = session.getMapper(NumberReferenceMapper.class);
        var segments = session.getMapper(NumberRuleSegmentMapper.class);
        rules = session.getMapper(NumberRuleMapper.class);
        var registry = new NumberReferenceRegistry(references, List.of());
        publisher = new NumberPublicationGateway(references, rules, segments, registry);
        operations = new NumberRuleTxService(rules, references, segments, registry);
        // 取号方先于发布器注册，不能依赖发布器主动向本实例注入登记结果。
        generator = new NumberGeneratorAccessor(rules, references, segments,
                new NumberReferenceRegistry(references, List.of()), new NumberVariableResolverRegistry(List.of()));
    }

    private static Target managed(String prefix, String scope) {
        return new Target(KEY, "出差申请", Kind.BILL, "MANAGED", scope, "MONTH", 1, List.of(
                new Segment(1, "FIXED", prefix, null, null, ""),
                new Segment(2, "DATE", "bill.bizDate", "yyyyMM", null, ""),
                new Segment(3, "SEQUENCE", null, null, 6, "")));
    }

    private void registerFeature() {
        database.jdbc.update("""
                INSERT INTO t_sys_feature(id, feature_key, app_id, default_name, source)
                SELECT ?, ?, id, '出差申请', 'PLUGIN' FROM t_sys_app ORDER BY id LIMIT 1
                """, FEATURE, KEY);
    }

    private String take(long orgId, LocalDate date) {
        return generator.nextNumber(INITIAL.referenceKey(), NumberGenerationContext.forOrganization(orgId, date));
    }

    @Test
    void publishingAndIssuingNumbersParticipateInTheCallersTransaction() {
        assertThrows(BizException.class, () -> publisher.publish(null, INITIAL, FEATURE, 1L));
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            registerFeature();
            publisher.preflight(null, INITIAL);
            assertFalse(publisher.ready(INITIAL));
            publisher.publish(null, INITIAL, FEATURE, 1L);
            assertTrue(publisher.ready(INITIAL));
            assertEquals("CCSQ202612000001", take(1, DATE));
            assertEquals("CCSQ202612000002", take(1, DATE));
            assertEquals("CCSQ202612000001", take(2, DATE));
            assertEquals("CCSQ202701000001", take(1, DATE.plusDays(1)));
            assertThrows(BizException.class, () -> publisher.preflight(INITIAL, managed("NEW", "GLOBAL")));
            var upgraded = managed("CX", "ORG");
            publisher.publish(INITIAL, upgraded, FEATURE, 1L);
            assertEquals("CX202612000003", take(1, DATE));
            var id = database.jdbc.queryForObject("SELECT id FROM t_sys_number_rule WHERE reference_key=? AND managed", Long.class, INITIAL.referenceKey());
            var rule = rules.selectDetailById(id);
            assertTrue(rule.getManaged());
            assertEquals("MANAGED", rule.getRuleSource());
            assertEquals(2L, rule.getUsageCount());
            assertThrows(BizException.class, () -> operations.updateEnabled(List.of(new NumberRuleStatusForm.Item(id, rule.getVersion())), false));
            assertThrows(BizException.class, () -> operations.delete(id, rule.getVersion()));
        });
        assertFalse(publisher.ready(INITIAL));
        assertEquals(0L, rules.countCounters(INITIAL.referenceKey() + ".managed"));
    }

    @Test
    void localRulesRequireExplicitBindingAndGlobalMasterDataRejectsOrgCounters() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            registerFeature();
            var target = new Target(KEY, "项目", Kind.MASTER_GLOBAL, "LOCAL", null, null, null, null);
            publisher.publish(null, target, FEATURE, 1L);
            assertFalse(publisher.ready(target));
            assertThrows(BizException.class, () -> take(1, DATE));
            var sequence = new NumberRuleSegmentForm();
            sequence.setSegmentType("SEQUENCE");
            sequence.setLength(4);
            sequence.setSort(1);
            var form = new NumberRuleSaveForm();
            form.setName("本地项目编号");
            form.setReferenceKey(target.referenceKey());
            form.setRuleKey(KEY + ".local");
            form.setScopeType("ORG");
            form.setStartValue(3);
            form.setResetPeriod("NEVER");
            form.setSegments(List.of(sequence));
            assertThrows(BizException.class, () -> operations.save(form));
            form.setScopeType("GLOBAL");
            long id = operations.save(form);
            var local = rules.selectDetailById(id);
            operations.setDefault(new NumberRuleDefaultForm(id, local.getVersion(), local.getReferenceVersion()));
            assertTrue(publisher.ready(target));
            assertEquals("0003", take(1, DATE));
            publisher.publish(target, target, FEATURE, 1L);
            assertEquals("0004", take(2, DATE));
        });
    }
}
