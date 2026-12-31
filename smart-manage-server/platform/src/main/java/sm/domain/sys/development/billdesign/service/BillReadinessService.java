package sm.domain.sys.development.billdesign.service;

import java.util.ArrayList;
import java.util.List;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import sm.domain.sys.development.billdesign.contract.BillDataPolicy;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.mapper.BillDesignMapper;
import sm.domain.sys.development.billdesign.model.form.BillDefinitionForm;
import sm.system.security.authorization.AdministratorOnly;
import sm.system.workflow.WorkflowReadiness.Coverage;

import static sm.domain.sys.development.billdesign.service.BillChecks.check;

/** 只读解析正式版本。工作台只需业务语义，不接触物理映射、插件参数、审批正文和编号流水。 */
@Service
@AdministratorOnly
@RequiredArgsConstructor
public class BillReadinessService {
    private final BillDesignMapper designs;
    private final BillReleaseChecks checks;
    private final BillWorkflowReadiness workflows;

    public record ObjectInfo(String key, String name, int version, boolean master, List<String> operations, BillDataPolicy policy,
            boolean automatic, boolean numberReady, Boolean attachmentRequired, boolean attachmentReady, boolean workflow,
            List<Reference> references, boolean hasServerPlugins) {
    }

    public record Reference(String key, String name, boolean master, boolean code, boolean saveRequired, boolean submitRequired) {
        static Reference of(BillDefinitionForm model, BillDescriptor target) {
            // 单据体允许为空。只有单头无条件必填的引用才能在没有业务输入时判定为阻断。
            var fields = model.entities().getFirst().fields().stream()
                    .filter(field -> field.objectRef() != null && target.objectKey().equals(field.objectRef().objectKey())).toList();
            return new Reference(target.objectKey(), target.name(), target.masterData() != null, "CODE".equals(target.definitionSource()),
                    fields.stream().anyMatch(field -> BillFieldChecks.needsValue(field, false)),
                    fields.stream().anyMatch(field -> BillFieldChecks.needsValue(field, true)));
        }
    }

    public ObjectInfo inspect(String key) {
        var release = designs.registeredRelease(key);
        check(release != null, "尚无可用的发布版本");
        var confirmed = checks.inspect(release, false);
        var model = confirmed.model();
        var targets = confirmed.targets().stream().map(item -> Reference.of(model, item)).toList();
        boolean server = model.plugins().stream().anyMatch(item -> item.enabled() && !item.event().startsWith("form.") && !item.event().startsWith("list."));
        var operations = new ArrayList<>(model.operations());
        BillActions.custom(model).stream().filter(command -> Boolean.TRUE.equals(command.enabled())).forEach(command -> operations.add(command.permission()));
        return new ObjectInfo(key, model.name(), release.version(), model.hasMasterData(), List.copyOf(operations), model.dataPolicy(),
                model.numbering() != null, confirmed.numberReady(), model.attachments() == null ? null : model.attachments().requiredOnSubmit(), confirmed.attachmentReady(),
                model.workflowEnabled(), targets, server);
    }

    public void requireWorkflow() {
        workflows.requireAvailable();
    }

    public Coverage routing(String key, int version, Long orgId) {
        return workflows.inspect(key, version, orgId);
    }
}
