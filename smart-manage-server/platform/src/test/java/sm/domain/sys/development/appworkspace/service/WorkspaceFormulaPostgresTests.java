package sm.domain.sys.development.appworkspace.service;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import sm.domain.sys.development.appworkspace.mapper.WorkspaceFormulaMapper;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaForm.Example;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaPublishForm;
import sm.domain.sys.development.appworkspace.model.form.WorkspaceFormulaTestForm;
import sm.domain.sys.development.formula.contract.FormulaCatalog;
import sm.domain.sys.development.formula.contract.FormulaSignature.Parameter;
import sm.domain.sys.development.formula.service.DefaultFormulaCatalog;
import sm.system.exception.BizException;
import sm.test.BillConversionFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class WorkspaceFormulaPostgresTests extends BillConversionFixture {
    @Override
    protected void registerProviders() {
        // 公式试算不依赖任何业务样板或代码单据。
    }

    @Test
    void releasesOnlyTestedVersionsAndShipsSnapshotsWithoutTheDesignLibrary() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var service = context.getBean(WorkspaceFormulaService.class);
            var scripts = service.simulate(new WorkspaceFormulaTestForm("normalizeText.v1", null, List.of(new Example(List.of("  申请 "), "申请"))));
            assertThat(scripts.getFirst().matches()).isTrue();
            var draft = service.save(form("verify_fee", 1, "multiplyRound.v1(amount, 0.95, 2)", "95"));
            var combined = form("verify_total", 1, "add.v1(custom.verify_fee.v1(amount), 5)", "100.00");
            var snapshot = service.save(combined);
            assertThat(snapshot.definition().dependencies()).isEmpty();
            assertThat(service.catalog()).noneMatch(item -> item.key().equals(draft.definition().key()));
            var release = service.publish(new WorkspaceFormulaPublishForm(draft.id(), draft.version()));
            assertThat(release.released()).isTrue();
            var samples = service.simulate(new WorkspaceFormulaTestForm(release.definition().key(), null, List.of(
                    new Example(List.of("100"), "95"), new Example(List.of("100"), "95.01"), new Example(List.of("100"), null))));
            assertThat(samples.getFirst().actual()).isEqualTo("95.00");
            assertThat(samples.getFirst().matches()).isTrue();
            assertThat(samples.get(1).matches()).isFalse();
            assertThat(samples.getLast().matches()).isNull();
            assertThat(release.version()).isGreaterThan(draft.version());
            assertThrows(BizException.class, () -> service.publish(new WorkspaceFormulaPublishForm(draft.id(), draft.version())));
            assertThat(service.simulate(new WorkspaceFormulaTestForm(null, combined, null)).getFirst().matches()).isTrue();
            var frozen = service.publish(new WorkspaceFormulaPublishForm(snapshot.id(), snapshot.version())).definition();
            var update = service.save(form("verify_fee", 2, "amount", "100"));
            service.publish(new WorkspaceFormulaPublishForm(update.id(), update.version()));
            assertThat(frozen.dependencies()).containsExactly(draft.definition());
            assertThat(new DefaultFormulaCatalog().evaluate(frozen.key(), frozen, List.of("100"))).isEqualTo("100.00");
            var invalid = service.save(form("verify_total", 2, "amount", "99"));
            assertThrows(BizException.class, () -> service.publish(new WorkspaceFormulaPublishForm(invalid.id(), invalid.version())));
            assertThat(service.catalog()).noneMatch(item -> item.key().equals(invalid.definition().key()));
        });
    }

    @Test
    void loadsAllVersionsInOneQueryAndFreezesInFirstUseOrder() {
        database.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var service = context.getBean(WorkspaceFormulaService.class);
            var first = service.save(form("source", 1, "amount", "100"));
            service.publish(new WorkspaceFormulaPublishForm(first.id(), first.version()));
            var second = service.save(form("source", 2, "add.v1(amount, 1)", "101"));
            service.publish(new WorkspaceFormulaPublishForm(second.id(), second.version()));
            var mapper = mock(WorkspaceFormulaMapper.class, delegatesTo(context.getBean(WorkspaceFormulaMapper.class)));
            var measured = new WorkspaceFormulaService(context.getBean(FormulaCatalog.class), mapper, context.getBean(WorkspaceFormulaTxService.class), json);
            var combined = form("combined", 1, "add.v1(custom.source.v2(amount), add.v1(custom.source.v1(amount), custom.source.v2(amount)))", "302");
            var draft = measured.save(combined);
            verify(mapper).selectList(any());
            verifyNoMoreInteractions(mapper);
            assertThat(draft.definition().dependencies()).containsExactly(second.definition(), first.definition());
            var published = service.publish(new WorkspaceFormulaPublishForm(draft.id(), draft.version()));
            assertThat(published.definition()).isEqualTo(draft.definition());
        });
    }

    private WorkspaceFormulaForm form(String number, int revision, String expression, String expected) {
        return new WorkspaceFormulaForm(null, null, number, revision, "应付金额", null,
                List.of(new Parameter("amount", "金额", "DECIMAL")), "DECIMAL", expression, List.of(new Example(List.of("100"), expected)));
    }
}
