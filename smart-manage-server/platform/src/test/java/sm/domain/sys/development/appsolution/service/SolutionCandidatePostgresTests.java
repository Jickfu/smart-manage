package sm.domain.sys.development.appsolution.service;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.mapstruct.factory.Mappers;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.sys.development.appsolution.converter.SolutionCandidateConverter;
import sm.domain.sys.development.appsolution.mapper.SolutionCandidateMapper;
import sm.domain.sys.development.appsolution.model.entity.AppSolutionEntity;
import sm.domain.sys.development.appsolution.model.form.SolutionApproveForm;
import sm.domain.sys.development.appsolution.model.form.SolutionCandidateInstallForm;
import sm.domain.sys.development.appsolution.model.form.SolutionDiscardForm;
import sm.domain.sys.development.appsolution.model.form.SolutionIdForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPageForm;
import sm.domain.sys.development.appsolution.model.form.SolutionPlanForm;
import sm.domain.sys.development.appsolution.model.form.SolutionReviewForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionDirectoryPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionPlanVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionReviewVO;
import sm.domain.sys.development.appsolution.model.vo.SolutionStepVO;
import sm.domain.sys.development.billconversion.contract.ConversionDelivery;
import sm.domain.sys.development.billdesign.contract.BillDelivery;
import sm.domain.sys.development.billprint.contract.PrintDelivery;
import sm.domain.sys.development.report.contract.ReportDelivery;
import sm.system.exception.BizException;
import sm.system.persistence.audit.BaseEntityAuditMetaObjectHandler;
import sm.system.security.context.CurrentOperatorProvider;
import sm.system.security.context.CurrentUserContext;
import sm.system.workflow.WorkflowInstallation;
import sm.system.workflow.WorkflowReview.Assessment;
import sm.system.workflow.WorkflowReview.Flow;
import sm.system.workflow.WorkflowReview.Settings;
import sm.test.PostgresWriteFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 使用真实候选表和版本插件，仅替换依赖评估结果以独立制造环境变化。 */
@EnabledIfSystemProperty(named = "smartManage.postgresIntegration", matches = "true")
class SolutionCandidatePostgresTests {
    private static final String KEY = "demo.office.travel";
    private static final Settings SETTINGS = new Settings(List.of(), List.of(), List.of(), List.of());
    private final JsonMapper json = JsonMapper.builder().build();
    private final PostgresWriteFixture db = new PostgresWriteFixture(SolutionCandidateMapper.class);
    private final SolutionArchive archive = new SolutionArchive(json);
    private final SolutionPlanner planner = mock(SolutionPlanner.class);
    private final WorkflowInstallation workflow = mock(WorkflowInstallation.class);
    private SolutionLedger ledger;
    private SolutionCandidateMapper mapper;
    private SolutionCandidateService service;
    private SolutionInstallService installer;

    @BeforeEach
    void setup() throws Exception {
        var operator = mock(CurrentOperatorProvider.class);
        when(operator.getCurrentUserIdOrNull()).thenReturn(1L);
        var session = db.session();
        GlobalConfigUtils.getGlobalConfig(session.getConfiguration()).setMetaObjectHandler(new BaseEntityAuditMetaObjectHandler(operator));
        mapper = session.getMapper(SolutionCandidateMapper.class);
        var user = mock(CurrentUserContext.class);
        when(user.getUserId()).thenReturn(1L);
        var reviewer = new SolutionReviewer(archive, planner, json);
        var tx = new SolutionCandidateTxService(mapper, reviewer, user, json);
        var beans = new DefaultListableBeanFactory();
        beans.registerSingleton("workflow", workflow);
        ledger = spy(new SolutionLedger(db.jdbc, user, json));
        var installation = new SolutionInstallTxService(ledger, planner, mock(BillDelivery.class), mock(ConversionDelivery.class), mapper, reviewer, beans.getBeanProvider(WorkflowInstallation.class), user, mock(DirectoryWriter.class), mock(DirectoryLedger.class), mock(ReportDelivery.class), mock(PrintDelivery.class));
        installer = new SolutionInstallService(archive, mapper, reviewer, transactional(SolutionInstallTxService.class, installation));
        service = new SolutionCandidateService(mapper, Mappers.getMapper(SolutionCandidateConverter.class), tx, reviewer);
        when(workflow.install(any(), any())).thenReturn(List.of(new WorkflowInstallation.Installed("approval", 1, "a".repeat(64), List.of("启用差旅审批 V1"))));
        evidence("第一次任职", List.of());
    }

    private <T> T transactional(Class<T> type, T target) {
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(db.transaction.getTransactionManager(), new AnnotationTransactionAttributeSource()));
        return type.cast(proxy.getProxy());
    }

    private void evidence(String evidence, List<String> issues) {
        evidence(evidence, issues, null);
    }

    private void evidence(String evidence, List<String> issues, SolutionDirectoryPlanVO directory) {
        var step = new SolutionStepVO("FLOW", "approval", "出差审批", "CREATE", 1, 0, 1, List.of(), null);
        var plan = new SolutionPlanVO("travel", "差旅", "", "", "demo.office", "1.0.0", "", "", null, List.of(step), issues, List.of(), true, List.of(), directory, List.of());
        var flow = new Flow("approval", KEY, true, "{}", List.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), Map.of());
        var assessment = new Assessment(List.of(flow), List.of(), List.of(), Map.of(), Map.of(), List.of(), List.of(), List.of(), issues, evidence, List.of(new WorkflowInstallation.Plan("approval", "出差审批", flow.business(), "{}", 0, 1, "{}")));
        when(planner.review(any(), any())).thenReturn(new SolutionPlanner.Review(new SolutionPlanner.Plan(plan, null, List.of(), List.of(), List.of(), null, List.of(), null, List.of()), assessment));
    }

    private SolutionReviewForm create() {
        return create(null);
    }

    private SolutionReviewForm create(SolutionDirectory directory) {
        var solution = new AppSolutionEntity();
        solution.setNumber("travel");
        solution.setName("差旅");
        solution.setLineage(UUID.randomUUID().toString());
        solution.setApplication("demo.office");
        var bill = new BillDelivery.Snapshot(KEY, "出差申请", 1, "{\"objectKey\":\"demo.office.travel\",\"name\":\"出差申请\"}", Map.of(), true, 2);
        var flow = new SolutionArchive.Flow("approval", "出差审批", 1, "{}");
        var zip = archive.create(solution, "1.0.0", "", List.of(bill), List.of(), List.of(flow), directory);
        return new SolutionReviewForm(null, null, Base64.getEncoder().encodeToString(zip), SETTINGS);
    }

    private static SolutionApproveForm approval(SolutionReviewVO saved) {
        return new SolutionApproveForm(saved.candidate().id(), saved.candidate().version(), saved.reviewId());
    }

    private int count() {
        return db.jdbc.queryForObject("SELECT count(*) FROM t_sys_app_solution_candidate", Integer.class);
    }

    @Test
    void preflightAndCandidateQueriesStartTransactionsForBackfillValidation() {
        // 不在外围测试事务中调用，确保预检自身能够读取历史行并锁定被引用资料。
        var form = create();
        var saved = db.transaction.execute(status -> service.saveCandidate(form));
        try {
            var review = planner.review(archive.read(form.content()), SETTINGS);
            doAnswer(invocation -> {
                requireBackfillTransaction();
                return review;
            }).when(planner).review(any(), any());
            when(planner.plan(any())).thenAnswer(invocation -> {
                requireBackfillTransaction();
                return review.plan();
            });
            var planning = new AppSolutionTxService(null, null, ledger, planner, null, null, null, archive, null, null, json, null, mock(PrintDelivery.class));
            var solutions = new AppSolutionService(null, null, ledger, null, null, null, transactional(AppSolutionTxService.class, planning), json, archive, null, null, mock(PrintDelivery.class));
            var reviewer = new SolutionReviewer(archive, planner, json);
            var candidate = new SolutionCandidateTxService(mapper, reviewer, null, json);
            var candidates = new SolutionCandidateService(mapper, Mappers.getMapper(SolutionCandidateConverter.class),
                    transactional(SolutionCandidateTxService.class, candidate), reviewer);
            assertThat(solutions.plan(new SolutionPlanForm(form.content()))).isEqualTo(review.plan().view());
            assertThat(candidates.previewCandidate(form).reviewId()).isEmpty();
            assertThat(candidates.candidateDetail(new SolutionIdForm(saved.candidate().id())).reviewId()).isEqualTo(saved.reviewId());
        } finally {
            clear(saved);
        }
    }

    private static void requireBackfillTransaction() {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
    }

    @Test
    void bootstrapRequiresConsentAndInvalidatesApprovalWhenDirectoryEvidenceChanges() {
        db.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var app = new SolutionDirectory.Application("office", "办公", "app", "#165dff", 1, null);
            var menu = new SolutionDirectory.Menu("travel", "出差申请", null, KEY, "demo:office:travel:listPage", null, null, 0, true);
            evidence("第一次任职", List.of(), new SolutionDirectoryPlanVO(true, true, "首次", List.of()));
            var draft = service.saveCandidate(create(new SolutionDirectory(app, List.of(menu))));
            var candidate = draft.candidate();
            var failure = assertThrows(BizException.class, () -> service.approveCandidate(approval(draft)));
            assertThat(failure.getMsg()).contains("确认首次创建应用");
            var approved = service.approveCandidate(new SolutionApproveForm(candidate.id(), candidate.version(), draft.reviewId(), true));
            assertThat(approved.approved()).isTrue();
            evidence("第一次任职", List.of(), new SolutionDirectoryPlanVO(true, true, "已变化", List.of()));
            assertThat(service.candidateDetail(new SolutionIdForm(candidate.id())).approved()).isFalse();
        });
    }

    @Test
    void previewIsReadOnlyAndReviewChecksIdentityRevisionAndLiveEvidence() {
        db.transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var form = create();
            int before = count();
            assertThat(service.previewCandidate(form).reviewId()).isEmpty();
            assertThat(count()).isEqualTo(before);
            var saved = service.saveCandidate(form);
            var candidate = saved.candidate();
            var detail = new SolutionIdForm(candidate.id());
            assertThat(service.candidateDetail(detail).reviewId()).isEqualTo(saved.reviewId()).isNotBlank();
            assertThat(service.candidatePage(new SolutionPageForm()).getRecords()).anyMatch(item -> item.id().equals(candidate.id()));
            var other = service.saveCandidate(form);
            assertThat(other.reviewId()).isNotEqualTo(saved.reviewId());
            assertThrows(BizException.class, () -> service.approveCandidate(new SolutionApproveForm(candidate.id(), candidate.version(), other.reviewId())));
            evidence("任职调整", List.of());
            assertThrows(BizException.class, () -> service.approveCandidate(approval(saved)));
            var latest = service.candidateDetail(detail);
            var approved = service.approveCandidate(approval(latest));
            assertThat(approved.approved()).isTrue();
            assertThat(approved.candidate().reviewerId()).isEqualTo(1L);
            assertThat(service.candidateDetail(detail).approved()).isTrue();
            assertThrows(BizException.class, () -> service.approveCandidate(approval(latest)));
            evidence("人员失效", List.of("找不到目标人员"));
            var stale = service.candidateDetail(detail);
            assertThat(stale.approved()).isFalse();
            assertThat(stale.reviewId()).isEmpty();
            var edited = service.saveCandidate(new SolutionReviewForm(candidate.id(), stale.candidate().version(), null, SETTINGS));
            assertThat(edited.candidate().status()).isEqualTo("DRAFT");
            assertThat(edited.candidate().reviewTime()).isNull();
            assertThat(edited.candidate().reviewerId()).isNull();
            assertThrows(BizException.class, () -> service.discardCandidate(new SolutionDiscardForm(candidate.id(), candidate.version())));
            service.discardCandidate(new SolutionDiscardForm(candidate.id(), edited.candidate().version()));
            assertThrows(BizException.class, () -> service.candidateDetail(detail));
            assertThat(count()).isEqualTo(before + 2);
        });
    }

    private static SolutionCandidateInstallForm request(SolutionReviewVO reviewed) {
        return new SolutionCandidateInstallForm(reviewed.candidate().id(), reviewed.candidate().version(), reviewed.reviewId(), UUID.randomUUID().toString());
    }

    @Test
    void refusesUnapprovedStaleAndMismatchedInstallations() {
        var saved = db.transaction.execute(status -> service.saveCandidate(create()));
        try {
            assertThat(installer.installCandidate(request(saved)).status()).isEqualTo("FAILED");
            var approved = db.transaction.execute(status -> service.approveCandidate(approval(saved)));
            var command = request(approved);
            evidence("任职已变化", List.of());
            var failure = installer.installCandidate(command);
            assertThat(failure.status()).isEqualTo("FAILED");
            assertThat(failure.message()).contains("重新核对", "未写入业务变更");
            assertThat(failure.items()).isEmpty();
            evidence("第一次任职", List.of());
            assertThat(installer.installCandidate(command)).isEqualTo(failure);
            var other = new SolutionCandidateInstallForm(command.id(), command.version(), "1".repeat(64), command.requestId());
            assertThrows(BizException.class, () -> installer.installCandidate(other));
            verify(workflow, never()).install(any(), any());
        } finally {
            clear(saved);
        }
    }

    @Test
    void rollbackAndRetryPreserveOneSuccessfulReceiptAndOneFlowBaseline() throws Exception {
        var reviewed = db.transaction.execute(status -> service.approveCandidate(approval(service.saveCandidate(create()))));
        var command = request(reviewed);
        try {
            // 在正式发布和安装指针都写完后模拟故障。失败记录必须另行提交，原核准仍可用于新请求。
            doAnswer(invocation -> {
                invocation.callRealMethod();
                throw new IllegalStateException("模拟最后一步失败");
            }).doCallRealMethod().when(ledger).activate(any(), any(), any());
            var failed = installer.installCandidate(request(reviewed));
            assertThat(failed.status()).isEqualTo("FAILED");
            assertThat(failed.message()).contains("登记安装回执", "已回滚").doesNotContain("模拟最后一步失败");
            assertThat(failed.items()).extracting(SolutionStepVO::key).containsExactly("approval");
            assertThat(ledger.installed("travel")).isNull();
            assertThat(flowBaselines(reviewed)).isEmpty();
            var detail = new SolutionIdForm(command.id());
            assertThat(service.candidateDetail(detail).approved()).isTrue();
            db.verifyContention(() -> assertThat(installer.installCandidate(command).status()).isEqualTo("SUCCESS"),
                    () -> assertThat(installer.installCandidate(command).status()).isEqualTo("SUCCESS"));
            var installed = installer.installCandidate(command);
            assertThat(installed.items().getFirst().changes()).containsExactly("启用差旅审批 V1");
            assertThat(flowBaselines(reviewed)).containsExactly("a".repeat(64));
            assertThat(service.candidatePage(new SolutionPageForm()).getRecords())
                    .anyMatch(item -> item.id().equals(command.id()) && item.status().equals("INSTALLED") && command.requestId().equals(item.requestId()));
            assertThrows(BizException.class, () -> service.candidateDetail(detail));
            assertThat(installer.installCandidate(request(reviewed)).status()).isEqualTo("FAILED");
            verify(workflow, times(2)).install(any(), any());
        } finally {
            clear(reviewed);
        }
    }

    private List<String> flowBaselines(SolutionReviewVO reviewed) {
        return db.jdbc.queryForList("SELECT digest FROM t_sys_app_solution_member WHERE lineage=? AND kind='FLOW' AND resource_key='approval'",
                String.class, reviewed.candidate().lineage());
    }

    private void clear(SolutionReviewVO reviewed) {
        String lineage = reviewed.candidate().lineage();
        db.jdbc.update("DELETE FROM t_sys_app_solution_candidate WHERE id=?", reviewed.candidate().id());
        db.jdbc.update("DELETE FROM t_sys_app_solution_member WHERE lineage=?", lineage);
        db.jdbc.update("DELETE FROM t_sys_app_solution_install WHERE lineage=?", lineage);
        db.jdbc.update("DELETE FROM t_sys_app_solution_run WHERE lineage=?", lineage);
    }

    @Test
    void approvalAndDiscardCannotBothWinWithTheSameVersion() throws Exception {
        var saved = db.transaction.execute(status -> service.saveCandidate(create()));
        var candidate = saved.candidate();
        try {
            db.verifyContention(() -> service.approveCandidate(approval(saved)), () -> assertThrows(BizException.class,
                    () -> service.discardCandidate(new SolutionDiscardForm(candidate.id(), candidate.version()))));
            assertThat(service.candidateDetail(new SolutionIdForm(candidate.id())).approved()).isTrue();
        } finally {
            db.jdbc.update("DELETE FROM t_sys_app_solution_candidate WHERE id=?", candidate.id());
        }
    }
}
