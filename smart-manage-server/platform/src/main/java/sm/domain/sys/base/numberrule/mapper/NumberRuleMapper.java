package sm.domain.sys.base.numberrule.mapper;

import java.util.List;
import java.util.Set;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleListForm;
import sm.domain.sys.base.numberrule.model.vo.NumberReferenceVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleUsageVO;
import sm.domain.sys.base.numberrule.model.vo.NumberRuleVO;
import sm.system.query.ListSqlQuery;

@Mapper
public interface NumberRuleMapper extends BaseMapper<NumberRuleEntity> {
    /** 规则写入先锁规则，再判断引用关系；批量操作按 ID 排序。 */
    @Select("""
            <script>
            SELECT * FROM t_sys_number_rule WHERE id IN
            <foreach collection="ids" item="id" open="(" separator="," close=")">#{id}</foreach>
            ORDER BY id FOR UPDATE
            </script>
            """)
    List<NumberRuleEntity> selectForUpdate(@Param("ids") List<Long> ids);

    /** 取号与分类保存可共享规则，阻止校验和写入之间规则被停用或删除。 */
    @Select("SELECT * FROM t_sys_number_rule WHERE rule_key = #{ruleKey} FOR SHARE")
    NumberRuleEntity selectForShare(@Param("ruleKey") String ruleKey);

    Page<NumberRuleVO> selectListPage(Page<NumberRuleVO> page, @Param("form") NumberRuleListForm form,
            @Param("listQuery") ListSqlQuery listQuery);

    NumberRuleVO selectDetailById(@Param("id") Long id);

    List<NumberReferenceVO> selectReferences();

    Long nextValue(@Param("ruleKey") String ruleKey, @Param("scopeKey") String scopeKey,
            @Param("periodKey") String periodKey, @Param("startValue") Long startValue);

    long countCategoryReferences(@Param("ruleKey") String ruleKey, @Param("automaticOnly") boolean automaticOnly);

    /** 规则调整时只读取会参与取号的分类编码。 */
    record CategoryNumber(String ruleKey, String number) {
    }

    List<CategoryNumber> selectAutomaticCategoryNumbers(@Param("ruleKeys") Set<String> ruleKeys);

    long countDefaultReferences(@Param("ruleKey") String ruleKey);

    @Select("""
            SELECT id, number, name, number_mode, enabled FROM t_sys_basic_data_category
            WHERE number_rule_key = #{ruleKey} ORDER BY number, id
            """)
    List<NumberRuleUsageVO.Category> selectBoundCategories(@Param("ruleKey") String ruleKey);

    record CategoryCounts(int automatic, int manual) {
    }

    @Select("""
            SELECT count(*) FILTER (WHERE number_mode != 'MANUAL')::integer AS automatic,
                   count(*) FILTER (WHERE number_mode = 'MANUAL')::integer AS manual
            FROM t_sys_basic_data_category WHERE number_rule_key = #{ruleKey}
            """)
    CategoryCounts selectCategoryCounts(@Param("ruleKey") String ruleKey);

    // PostgreSQL 按码点计数。补充平面字符在浏览器和 Java 中占两个 UTF-16 单元，需额外计一位。
    @Select("""
            SELECT COALESCE(MAX(length(number) + regexp_count(number COLLATE "C", U&'[\\+010000-\\+10FFFF]')), 0)
            FROM t_sys_org WHERE NOT archived
            """)
    int maxOrganizationNumberLength();

    long countCounters(@Param("ruleKey") String ruleKey);
}
