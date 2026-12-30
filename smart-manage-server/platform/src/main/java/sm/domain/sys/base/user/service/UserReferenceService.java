package sm.domain.sys.base.user.service;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.user.contract.UserReference;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

/** 用户跨领域引用服务，只查询契约声明的字段。 */
@Service
@RequiredArgsConstructor
public class UserReferenceService implements UserReferenceReader {

    private final UserMapper mapper;

    @Override
    public UserReference require(Long userId) {
        requireUserId(userId);
        List<UserReference> references = mapper.selectReferencesByIds(List.of(userId));
        if (references.isEmpty()) {
            throw new BizException(ResultEnum.NOT_FOUND, "用户不存在");
        }
        return references.getFirst();
    }

    @Override
    public UserReference requireEnabled(Long userId) {
        UserReference reference = require(userId);
        requireEnabled(reference);
        return reference;
    }

    @Override
    public Map<Long, UserReference> findByIds(Collection<Long> userIds) {
        return loadReferences(userIds, false);
    }

    @Override
    public Map<Long, UserReference> requireEnabledByIds(Collection<Long> userIds) {
        return loadReferences(userIds, true);
    }

    @Override
    public Set<String> findEnabledNumbers(Set<String> numbers) {
        return enabledIdsByNumbers(numbers).keySet();
    }

    @Override
    public Map<String, Long> enabledIdsByNumbers(Set<String> numbers) {
        if (numbers.isEmpty()) {
            return Map.of();
        }
        return mapper.selectList(new LambdaQueryWrapper<UserEntity>().select(UserEntity::getId, UserEntity::getNumber)
                .eq(UserEntity::getEnabled, true).in(UserEntity::getNumber, numbers))
                .stream().collect(Collectors.toUnmodifiableMap(UserEntity::getNumber, UserEntity::getId));
    }

    private Map<Long, UserReference> loadReferences(Collection<Long> userIds, boolean requireEnabled) {
        List<Long> normalizedUserIds = normalizeUserIds(userIds);
        if (normalizedUserIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, UserReference> referenceById = new LinkedHashMap<>();
        for (UserReference reference : mapper.selectReferencesByIds(normalizedUserIds)) {
            referenceById.put(reference.id(), reference);
        }
        Map<Long, UserReference> orderedReferences = new LinkedHashMap<>();
        for (Long userId : normalizedUserIds) {
            UserReference reference = referenceById.get(userId);
            if (requireEnabled) {
                if (reference == null) {
                    throw new BizException(ResultEnum.NOT_FOUND, "用户不存在: " + userId);
                }
                requireEnabled(reference);
            }
            if (reference != null) {
                orderedReferences.put(userId, reference);
            }
        }
        return Collections.unmodifiableMap(orderedReferences);
    }

    private List<Long> normalizeUserIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Long> distinctUserIds = new LinkedHashSet<>();
        for (Long userId : userIds) {
            requireUserId(userId);
            distinctUserIds.add(userId);
        }
        return List.copyOf(distinctUserIds);
    }

    private void requireUserId(Long userId) {
        if (userId == null) {
            throw new BizException(ResultEnum.PARAM_ERROR, "用户ID不能为空");
        }
    }

    private void requireEnabled(UserReference reference) {
        if (!reference.enabled()) {
            throw new BizException(ResultEnum.PARAM_ERROR,
                    "用户已禁用，不能作为业务引用: " + reference.id());
        }
    }
}
