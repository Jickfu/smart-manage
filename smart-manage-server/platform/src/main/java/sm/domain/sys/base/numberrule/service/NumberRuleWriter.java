package sm.domain.sys.base.numberrule.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;

import sm.domain.sys.base.numberrule.mapper.NumberRuleMapper;
import sm.domain.sys.base.numberrule.mapper.NumberRuleSegmentMapper;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleEntity;
import sm.domain.sys.base.numberrule.model.entity.NumberRuleSegmentEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 手工维护和对象发布共用的规则聚合写入。变更格式不重置任何计数器。 */
final class NumberRuleWriter {
    private NumberRuleWriter() {
    }

    static void write(NumberRuleMapper mapper, NumberRuleSegmentMapper segmentMapper,
            NumberRuleEntity entity, List<NumberRuleSegmentEntity> segments) {
        entity.setPattern(NumberSegmentRenderer.compilePattern(segments));
        int affected = entity.getId() == null ? mapper.insert(entity) : mapper.updateById(entity);
        if (affected != 1) {
            throw new BizException(ResultEnum.DATA_CONFLICT, "编号规则已被其他用户修改");
        }
        segmentMapper.delete(new LambdaQueryWrapper<NumberRuleSegmentEntity>()
                .eq(NumberRuleSegmentEntity::getRuleKey, entity.getRuleKey()));
        for (NumberRuleSegmentEntity segment : segments) {
            segment.setRuleKey(entity.getRuleKey());
            if (segmentMapper.insert(segment) != 1) {
                throw new BizException(ResultEnum.PERSISTENCE_ERROR, "编号格式段保存失败");
            }
        }
    }
}
