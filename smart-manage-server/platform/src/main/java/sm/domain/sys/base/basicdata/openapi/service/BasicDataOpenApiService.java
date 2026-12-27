package sm.domain.sys.base.basicdata.openapi.service;

import java.util.List;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.basicdata.mapper.BasicDataCategoryMapper;
import sm.domain.sys.base.basicdata.mapper.BasicDataItemMapper;
import sm.domain.sys.base.basicdata.model.entity.BasicDataCategoryEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 基础资料的稳定外部投影，不暴露内部雪花 ID。 */
@Service
@RequiredArgsConstructor
public class BasicDataOpenApiService {
    private final BasicDataCategoryMapper categoryMapper;
    private final BasicDataItemMapper itemMapper;

    public BasicDataResponse queryByCategory(String categoryNumber) {
        BasicDataCategoryEntity category = categoryMapper.selectOne(
                new LambdaQueryWrapper<BasicDataCategoryEntity>()
                        .eq(BasicDataCategoryEntity::getNumber, categoryNumber));
        if (category == null || !Boolean.TRUE.equals(category.getEnabled())) {
            throw new BizException(ResultEnum.NOT_FOUND, "基础资料分类不存在或未启用");
        }
        List<BasicDataItem> items = itemMapper.selectEffectiveLeaves(category.getId()).stream()
                .map(item -> new BasicDataItem(item.number(), item.name(), item.parentNumber(), item.numberPath(), item.namePath()))
                .toList();
        return new BasicDataResponse(category.getNumber(), category.getName(), items);
    }

    public record BasicDataResponse(String categoryNumber, String categoryName,
            List<BasicDataItem> items) {
    }

    public record BasicDataItem(String number, String name, String parentNumber,
            String numberPath, String namePath) {
    }
}
