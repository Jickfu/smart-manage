package sm.domain.sys.development.billconversion.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.billconversion.mapper.BillPushMapper;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Release;
import sm.domain.sys.development.billconversion.mapper.BillPushMapper.Row;
import sm.domain.sys.development.billconversion.model.entity.BillPushEntity;
import sm.domain.sys.development.billconversion.model.vo.PushRelationVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillLookup;
import sm.domain.sys.development.billdesign.contract.BillObjectGateway;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;
import sm.system.security.context.CurrentUserContext;

/** 联查一层上下游，分录名称使用原规则版本，当前名称和编辑权由单据提供方逐条核定。 */
@Component
@RequiredArgsConstructor
class PushRelations {
    private final BillObjectGateway gateway;
    private final BillPushMapper mapper;
    private final JsonMapper json;
    private final CurrentUserContext user;

    private record RuleVersion(long id, int version) {
    }

    private record Labels(String name, Map<String, String> source, Map<String, String> target) {
    }

    private record Link(BillPushEntity relation, boolean upstream) {
        String key() {
            return upstream ? relation.getSourceKey() : relation.getTargetKey();
        }

        long id() {
            return upstream ? relation.getSourceId() : relation.getTargetId();
        }

        boolean deleted() {
            return relation.getDeletedAt() != null;
        }
    }

    List<PushRelationVO> visible(long ownerOrgId, String objectKey, long id) {
        var links = new ArrayList<Link>();
        Map<String, Set<Long>> requested = new HashMap<>();
        // 用已授权单头的真实归属定位关联，对端仍按当前任职组织下的读取范围逐一授权。
        for (var relation : mapper.relations(ownerOrgId, objectKey, id)) {
            var link = new Link(relation, relation.getTargetKey().equals(objectKey) && relation.getTargetId() == id);
            // 已删除单据无法再复核数据归属。仅原下推人可在仍有对象读取权限时看到历史凭证。
            if (link.deleted() && (link.upstream() || !Objects.equals(relation.getCreateUser(), user.getUserId()))) {
                continue;
            }
            links.add(link);
            var ids = requested.computeIfAbsent(link.key(), ignored -> new HashSet<>());
            if (!link.deleted()) {
                ids.add(link.id());
            }
        }

        // 按对象批量授权，不打乱关联的时间顺序。只有可见关联才读取行号和历史字段名称。
        var objects = new HashMap<String, BillLookup>();
        requested.forEach((key, ids) -> {
            try {
                objects.put(key, gateway.lookup(key, ids));
            } catch (BizException failure) {
                requireSkippable(failure);
            }
        });
        links.removeIf(link -> !objects.containsKey(link.key()) || !link.deleted() && !objects.get(link.key()).items().containsKey(link.id()));
        if (links.isEmpty()) {
            return List.of();
        }
        var ids = links.stream().map(link -> link.relation().getId()).toArray(Long[]::new);
        var labels = mapper.history(ids).stream().collect(Collectors.toMap(
                release -> new RuleVersion(release.ruleId(), release.publishedVersion()), this::loadLabels));
        var rows = rows(links, labels);
        // 已核验当前单头；只有出现计量行时才补查本端的字段授权，不逐行读取单据。
        if (rows.values().stream().flatMap(List::stream).anyMatch(row -> row.quantity() != null)) {
            objects.computeIfAbsent(objectKey, key -> gateway.lookup(key, Set.of()));
        }
        return links.stream().map(link -> view(link, objects, labels.get(version(link)),
                rows.getOrDefault(link.relation().getId(), List.of()))).toList();
    }

    private static RuleVersion version(Link link) {
        return new RuleVersion(link.relation().getRuleId(), link.relation().getPublishedVersion());
    }

    private Map<Long, List<Row>> rows(List<Link> links, Map<RuleVersion, Labels> labels) {
        var ids = links.stream().filter(link -> !labels.get(version(link)).target().isEmpty())
                .map(link -> link.relation().getId()).toArray(Long[]::new);
        return ids.length == 0 ? Map.of() : mapper.rows(ids).stream().collect(Collectors.groupingBy(Row::pushId));
    }

    private static PushRelationVO view(Link link, Map<String, BillLookup> objects, Labels history, List<Row> lines) {
        var relation = link.relation();
        var object = objects.get(link.key());
        var item = link.deleted() ? new BillLookup.Item(relation.getTargetNumber(), false) : object.items().get(link.id());
        var rows = lines.stream().map(row -> {
            boolean readable = row.quantity() != null && PushQuantityLedger.readable(row, objects.get(relation.getSourceKey()), objects.get(relation.getTargetKey()));
            return new PushRelationVO.Row(
                    Objects.requireNonNull(history.source().get(row.sourceEntry())), row.sourceRowId(),
                    Objects.requireNonNull(history.target().get(row.targetEntry())), row.targetRowId(), row.deleted(),
                    readable ? row.quantity().stripTrailingZeros().toPlainString() : null,
                    readable ? row.originalQuantity().stripTrailingZeros().toPlainString() : null);
        }).toList();
        return new PushRelationVO(link.upstream() ? "UPSTREAM" : "DOWNSTREAM", link.key(), object.name(), link.id(), item.number(), item.editable(),
                link.deleted(), history.name(), relation.getPublishedVersion(), relation.getCreateTime(), rows, relation.getId());
    }

    private Labels loadLabels(Release release) {
        var snapshot = json.readValue(release.definition(), ConversionSnapshot.class);
        if (snapshot.rule().entries().stream().noneMatch(entry -> "EACH".equals(entry.mode()))) {
            return new Labels(release.name(), Map.of(), Map.of());
        }
        return new Labels(release.name(), names(snapshot.source()), names(snapshot.target()));
    }

    private static Map<String, String> names(BillDescriptor descriptor) {
        return descriptor.entries().stream().collect(Collectors.toUnmodifiableMap(BillDescriptor.Entry::id, BillDescriptor.Entry::name));
    }

    static void requireSkippable(BizException failure) {
        if (!Set.of(ResultEnum.PERMISSION_ERROR.getCode(), ResultEnum.NOT_FOUND.getCode(), ResultEnum.DATA_CONFLICT.getCode(),
                ResultEnum.PARAM_ERROR.getCode()).contains(failure.getCode())) {
            throw failure;
        }
    }
}
