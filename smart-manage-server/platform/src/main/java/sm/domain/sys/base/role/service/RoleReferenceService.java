package sm.domain.sys.base.role.service;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.role.mapper.RoleMapper;
import sm.domain.sys.base.role.model.entity.RoleEntity;

/** 只读取业务编码与标识，未找到的引用由业务方按使用位置报告。 */
@Service
@RequiredArgsConstructor
public class RoleReferenceService implements RoleReferenceReader {
    private final RoleMapper mapper;

    @Override
    public Map<Long, String> numbersByIds(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<RoleEntity>().select(RoleEntity::getId, RoleEntity::getNumber).in(RoleEntity::getId, ids))
                .stream().collect(Collectors.toUnmodifiableMap(RoleEntity::getId, RoleEntity::getNumber));
    }

    @Override
    public Set<String> findNumbers(Set<String> numbers) {
        return references(Set.of(), numbers).values().stream().map(Role::number).collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Map<Long, Role> references(Set<Long> ids, Set<String> numbers) {
        if (ids.isEmpty() && numbers.isEmpty()) {
            return Map.of();
        }
        var query = new LambdaQueryWrapper<RoleEntity>().select(RoleEntity::getId, RoleEntity::getNumber, RoleEntity::getName)
                .in(!ids.isEmpty(), RoleEntity::getId, ids)
                .or(!ids.isEmpty() && !numbers.isEmpty()).in(!numbers.isEmpty(), RoleEntity::getNumber, numbers);
        return mapper.selectList(query).stream().collect(Collectors.toUnmodifiableMap(RoleEntity::getId,
                item -> new Role(item.getId(), item.getNumber(), item.getName())));
    }
}
