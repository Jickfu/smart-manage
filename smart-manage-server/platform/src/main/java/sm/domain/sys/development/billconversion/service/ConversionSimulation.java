package sm.domain.sys.development.billconversion.service;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Component;

import sm.domain.sys.development.billconversion.model.vo.ConversionIssueVO;
import sm.domain.sys.development.billconversion.model.vo.ConversionTraceVO;
import sm.domain.sys.development.billconversion.model.vo.SimulationVO;
import sm.domain.sys.development.billdesign.contract.BillDescriptor;
import sm.domain.sys.development.billdesign.contract.BillDraft;
import sm.domain.sys.development.billdesign.contract.BillPreparation;

/** 比对映射结果与目标实际准备值，补充默认值及目标加工的取值依据。 */
@Component
class ConversionSimulation {

    SimulationVO complete(ConversionSnapshot snapshot, BillDraft draft, List<ConversionTraceVO> traces, BillPreparation prepared) {
        if (prepared.head() == null) {
            return empty("PARTIAL", List.of(), prepared.skipped());
        }
        describeChanges(snapshot.target(), draft, prepared, traces);
        return new SimulationVO(prepared.skipped().isEmpty() ? "PASSED" : "PARTIAL", List.of(), prepared.skipped(), List.copyOf(traces),
                draft.bizDate(), prepared.head(), prepared.entries());
    }

    static SimulationVO failed(List<ConversionIssueVO> issues) {
        return empty("FAILED", issues, List.of());
    }

    static SimulationVO empty(String status, List<ConversionIssueVO> issues, List<String> skipped) {
        return new SimulationVO(status, issues, skipped, List.of(), null, null, Map.of());
    }

    private void describeChanges(BillDescriptor target, BillDraft draft, BillPreparation prepared, List<ConversionTraceVO> traces) {
        compare("head", null, target.fields(), draft.values(), prepared.head().values(), traces);
        for (var entry : target.entries()) {
            var values = draft.entries().getOrDefault(entry.key(), List.of());
            var rows = prepared.entries().getOrDefault(entry.key(), List.of());
            for (int index = 0; index < rows.size(); index++) {
                compare(entry.id(), index + 1, entry.fields(), index < values.size() ? values.get(index) : Map.of(), rows.get(index).values(), traces);
            }
        }
    }

    private void compare(String scope, Integer row, List<BillDescriptor.Field> fields, Map<String, Object> before, Map<String, Object> after, List<ConversionTraceVO> traces) {
        for (var field : fields) {
            Object value = after.get(field.key());
            if (after.containsKey(field.key()) && !Objects.equals(value, before.get(field.key()))) {
                String description = field.writable() ? "目标默认值或写前加工" : "目标计算";
                traces.add(new ConversionTraceVO(scope, field.id(), row, List.of(), description, value));
            }
        }
    }
}
