package sm.domain.demo.office.travel.service;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.Test;

import sm.system.exception.BizException;
import sm.system.workflow.WorkflowBusiness.BusinessService;
import sm.system.workflow.WorkflowBusiness.FieldType;
import sm.system.workflow.WorkflowBusiness.Parameter;
import sm.system.workflow.WorkflowBusiness.ServiceContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TravelWorkflowParticipantTests {
    private final TravelWorkflowParticipant participant = new TravelWorkflowParticipant(null, null, null, null, null);
    private final ServiceContext leave = new ServiceContext("demo.office.leave", 42L, 100L, 1L, 7L);

    @Test
    void serviceSignaturesDistinguishPublicCalculationFromPrivateExpenseCreation() {
        assertThat(participant.services()).extracting(BusinessService::code).containsExactlyInAnyOrder("daysBetween", "createExpense");
        var calculation = participant.services().stream().filter(service -> "daysBetween".equals(service.code())).findFirst().orElseThrow();
        assertThat(calculation.privateToDocument()).isFalse();
        assertThat(calculation.writes()).isFalse();
        assertThat(calculation.inputs()).extracting(Parameter::key).containsExactly("startDate", "endDate");
        assertThat(calculation.output().type()).isEqualTo(FieldType.NUMBER);
        var create = participant.services().stream().filter(service -> "createExpense".equals(service.code())).findFirst().orElseThrow();
        assertThat(create.privateToDocument()).isTrue();
        assertThat(create.writes()).isTrue();
        assertThat(create.inputs()).containsExactly(new Parameter("travelId", "出差申请 ID", FieldType.TEXT, true));
        assertThat(create.output().key()).isEqualTo("expenseId");
        assertThat(create.output().type()).isEqualTo(FieldType.TEXT);
        assertThat(participant.conditionFields()).containsEntry("travel.id", FieldType.TEXT)
                .containsEntry("travel.startDate", FieldType.TEXT).containsEntry("travel.endDate", FieldType.TEXT);
    }

    @Test
    void anotherDocumentCanCalculateCalendarDaysButCannotCreateExpenses() {
        assertThat(participant.executeService(leave, "daysBetween", Map.of("startDate", "2024-02-28", "endDate", "2024-03-01"))).isEqualTo(BigDecimal.valueOf(2));
        assertThat(participant.executeService(leave, "daysBetween", Map.of("startDate", "2026-06-01", "endDate", "2026-06-01"))).isEqualTo(BigDecimal.ZERO);
        assertThrows(BizException.class, () -> participant.executeService(leave, "daysBetween", Map.of("startDate", "2025-02-29", "endDate", "2025-03-01")));
        assertThrows(BizException.class, () -> participant.executeService(leave, "daysBetween", Map.of("startDate", "2026-01-02", "endDate", "2026-01-01")));
        assertThrows(BizException.class, () -> participant.executeService(leave, "daysBetween", Map.of("startDate", "2026-01-02")));
        assertThrows(BizException.class, () -> participant.executeService(leave, "createExpense", Map.of("travelId", "42")));
    }
}
