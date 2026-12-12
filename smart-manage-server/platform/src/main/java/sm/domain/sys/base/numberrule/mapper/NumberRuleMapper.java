package sm.domain.sys.base.numberrule.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.form.NumberRuleListForm;
import sm.domain.sys.base.numberrule.model.vo.NumberReferenceVO;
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

    Long currentValue(@Param("ruleKey") String ruleKey, @Param("scopeKey") String scopeKey,
            @Param("periodKey") String periodKey);

    long countAutomaticCategoryReferences(@Param("ruleKey") String ruleKey);

    long countDefaultReferences(@Param("ruleKey") String ruleKey);

    long countCounters(@Param("ruleKey") String ruleKey);
}
