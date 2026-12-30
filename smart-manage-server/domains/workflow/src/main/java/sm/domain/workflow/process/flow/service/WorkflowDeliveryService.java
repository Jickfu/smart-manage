package sm.domain.workflow.process.flow.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.base.role.contract.RoleReferenceReader;
import sm.domain.sys.base.user.contract.UserReferenceReader;
import sm.domain.workflow.process.flow.mapper.BindingMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper;
import sm.domain.workflow.process.flow.mapper.ReleaseMapper.Dependencies;
import sm.domain.workflow.process.flow.model.entity.ReleaseEntity;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowDelivery;
import sm.system.workflow.WorkflowReview.Source;

import static sm.domain.workflow.process.flow.service.FlowRules.check;
import static sm.domain.workflow.process.flow.service.FlowRules.read;
import static sm.domain.workflow.process.flow.service.FlowRules.write;

/** 交付使用指定版本的只读快照。受限能力是否可执行由目标环境另行审核，不能从源库复制授权。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class WorkflowDeliveryService implements WorkflowDelivery {
    private final DeliveryCompiler compiler;
    private final ReleaseMapper releases;
    private final BindingMapper bindings;
    private final UserReferenceReader users;
    private final RoleReferenceReader roles;

    private record Package(String code, String name, int version, String business, int businessVersion, ObjectNode model, Map<String, DeliveryCompiler.Signature> services) {
    }

    @Override
    public List<Option> catalog(Set<String> billKeys) {
        if (billKeys.isEmpty()) {
            return List.of();
        }
        return releases.catalog(billKeys).stream().map(item -> new Option(item.code(), item.name(), item.version(), item.business(), rules(item))).toList();
    }

    static List<String> rules(Dependencies release) {
        // 流程的转换服务只属于源单。用发布时的版本标记判断，不能按服务名称猜测。
        String prefix = release.business() + ":";
        return read(release.services()).valueStream().map(JsonNode::asText).filter(key -> key.startsWith(prefix))
                .map(key -> key.substring(prefix.length())).distinct().sorted().toList();
    }

    @Override
    public String export(String code, int version, Candidate source) {
        var release = releases.selectOne(new LambdaQueryWrapper<ReleaseEntity>().eq(ReleaseEntity::getCode, code).eq(ReleaseEntity::getPublishedVersion, version));
        check(release != null, "流程指定发布版本不存在，请刷新并重新选择");
        check(source != null && release.getBusinessType().equals(source.business().key()), "流程绑定的业务单据与所选成员不一致");
        var model = FlowGraph.readModel(release.getModel());
        check(Integer.toString(source.sourceVersion()).equals(model.path("businessRevision").textValue()), "流程绑定的来源单据版本不一致，请核对并重新发布流程");
        model.remove(List.of("businessRevision", "approvalViewKey"));
        var versions = new LinkedHashMap<String, String>();
        for (var node : model.path("nodes")) {
            var current = (ObjectNode) node;
            check(!node.has("userNumbers") && !node.has("roleNumbers"), "流程节点含未解析的环境引用");
            current.remove("displayNames");
            if (node.has("serviceRevision")) {
                versions.put(node.path("id").asText(), current.remove("serviceRevision").asText());
            }
        }
        var services = compiler.compile(source, model, versions, Set.of(), null).services();
        new DeliveryParticipants(model, users, roles).export();
        DeliveryModel.validate(model, DeliveryCompiler.identifiers(source, model), null);
        return write(new Package(code, release.getName(), version, release.getBusinessType(), source.sourceVersion(), model, services));
    }

    @Override
    public Preview preview(Source source, Map<String, Candidate> candidates, boolean sameRelease) {
        var input = compiler.parse(source.code(), source.name(), source.version(), source.definition(), candidates, source.baseline());
        var declared = new DeliveryParticipants(input.model(), users, roles).preview(input.details(), input.issues(), sameRelease);
        var checked = compiler.validate(input, declared);
        if (sameRelease && input.issues().isEmpty()) {
            input.details().add("沿用目标流程 V" + checked.current().version() + "，不更改人员映射、适用方案或执行授权");
        } else if (!sameRelease && FlowGraph.restricted(write(input.model()))) {
            input.details().add("包含自动执行能力，需在目标环境重新审核授权");
        }
        return checked.preview();
    }

    @Override
    public List<String> impacts(Set<String> changedBills, Set<String> affectedRules) {
        if (changedBills.isEmpty() && affectedRules.isEmpty()) {
            return List.of();
        }
        var result = new ArrayList<String>();
        for (var binding : bindings.activeDependencies(changedBills, !affectedRules.isEmpty())) {
            var rules = rules(binding);
            boolean changed = changedBills.contains(binding.business());
            var affected = changed ? rules : rules.stream().filter(affectedRules::contains).toList();
            if (changed || !affected.isEmpty()) {
                String reason = affected.isEmpty() ? "单据换版，需复核字段和启动条件" : "转换 " + String.join("、", affected) + " 所依赖的单据换版，需复核流程并切换版本";
                result.add("启用方案 " + binding.name() + "（" + binding.code() + " 第" + binding.version() + "版） · " + reason);
            }
        }
        return result;
    }
}
