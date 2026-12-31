package sm.test;

import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import sm.domain.sys.base.numberrule.mapper.NumberReferenceMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.service.NumberRuleService;
import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.service.OrgNumberVariableResolver;

/** 精简的单据和方案集成测试装配正式编号模块，不使用替身发号。 */
public final class NumberingFixture {
    private NumberingFixture() {
    }

    public static void register(AnnotationConfigApplicationContext context, SqlSessionTemplate session) {
        context.registerBean(NumberReferenceMapper.class, () -> session.getMapper(NumberReferenceMapper.class));
        context.registerBean(NumberRuleMapper.class, () -> session.getMapper(NumberRuleMapper.class));
        context.registerBean(NumberRuleSegmentMapper.class, () -> session.getMapper(NumberRuleSegmentMapper.class));
        context.registerBean(OrgMapper.class, () -> session.getMapper(OrgMapper.class));
        context.register(OrgNumberVariableResolver.class);
        context.scan(NumberRuleService.class.getPackageName());
    }
}
