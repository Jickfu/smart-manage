package sm.domain.sys.scheduler.service;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.quartz.Job;
import org.springframework.context.ApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import sm.domain.extension.scheduler.ExtensionJob;
import sm.domain.sys.base.app.model.entity.AppEntity;
import sm.domain.sys.base.app.service.AppReferenceService;
import sm.domain.sys.scheduler.job.ArchiveSystemLogJob;
import sm.domain.sys.scheduler.job.CleanTempFileJob;
import sm.domain.sys.scheduler.job.PurgeSystemLogHistoryJob;
import sm.domain.sys.scheduler.model.form.JobSaveForm;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class JobDefinitionValidatorTests {

    private final ApplicationContext applicationContext = mock(ApplicationContext.class);
    private final AppReferenceService apps = mock(AppReferenceService.class);
    private final JobDefinitionValidator validator = new JobDefinitionValidator(applicationContext, JsonMapper.builder().build(), apps);

    @Test
    void resolvesRepeatedDefaultApplicationsWithOneRead() {
        AppEntity app = new AppEntity();
        app.setId(30L);
        app.setNumber("monitor");
        app.setName("监控");
        when(apps.findByNumbers(Set.of("monitor"))).thenReturn(List.of(app));
        when(applicationContext.getBeansOfType(Job.class)).thenReturn(Map.of(
                "archive", new ArchiveSystemLogJob(null), "purge", new PurgeSystemLogHistoryJob(null)));
        var metadata = validator.availableJobClasses();
        assertEquals(List.of("30", "30"), metadata.stream().map(item -> item.get("appId")).toList());
        verify(apps).findByNumbers(Set.of("monitor"));
        verifyNoMoreInteractions(apps);
    }

    @Test
    void rejectsExpiredSchedulesAndNonObjectParametersBeforeSave() {
        when(applicationContext.getBeansOfType(Job.class)).thenReturn(Map.of("clean", new CleanTempFileJob(null, null)));
        JobSaveForm expired = validForm();
        expired.setCronExpression("0 0 0 1 1 ? 2024");
        assertThrows(BizException.class, () -> validator.validate(expired));
        for (String parameters : List.of("null", "[]", "1", "invalid")) {
            JobSaveForm form = validForm();
            form.setJobData(parameters);
            assertThrows(BizException.class, () -> validator.validate(form));
        }
    }

    @Test
    void discoversPublishedMetadataFromAnotherDomain() {
        when(applicationContext.getBeansOfType(Job.class)).thenReturn(Map.of("extensionJob", new ExtensionJob()));

        Map<String, String> metadata = validator.availableJobClasses().getFirst();

        assertEquals(ExtensionJob.class.getName(), metadata.get("className"));
        assertEquals("扩展业务任务", metadata.get("description"));
        assertEquals("{\"batchSize\":10}", metadata.get("parameterTemplate"));
        assertEquals(ExtensionJob.class, validator.resolveJobClass(ExtensionJob.class.getName()));
    }

    @Test
    void rejectsInvalidCronExpression() {
        JobSaveForm form = validForm();
        form.setCronExpression("invalid");

        BizException exception = assertThrows(BizException.class, () -> validator.validate(form));

        assertEquals(ResultEnum.PARAM_ERROR.getCode(), exception.getCode());
    }

    @Test
    void rejectsJobClassThatIsNotRegisteredAsSpringBean() {
        when(applicationContext.getBeansOfType(Job.class)).thenReturn(Map.of());

        BizException exception = assertThrows(BizException.class, () -> validator.validate(validForm()));

        assertEquals(ResultEnum.CONFIG_ERROR.getCode(), exception.getCode());
    }

    @Test
    void acceptsRegisteredJobAndJsonlessParameters() {
        CleanTempFileJob job = new CleanTempFileJob(
                mock(sm.domain.sys.base.attachment.service.AttachmentService.class),
                mock(sm.domain.sys.base.fileartifact.service.FileArtifactService.class));
        when(applicationContext.getBeansOfType(Job.class)).thenReturn(Map.of("cleanTempFileJob", job));

        validator.validate(validForm());
    }

    private static JobSaveForm validForm() {
        JobSaveForm form = new JobSaveForm();
        form.setJobClassName(CleanTempFileJob.class.getName());
        form.setCronExpression("0 0 3 * * ?");
        return form;
    }
}
