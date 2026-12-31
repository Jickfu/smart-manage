package sm.domain.sys.development.appworkspace.controller;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import sm.domain.sys.development.appworkspace.model.form.WorkspaceInitializationForm;
import sm.domain.sys.development.appworkspace.service.WorkspaceInitializationService;
import sm.domain.sys.development.billexchange.service.BillExchangeService;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WorkspaceInitializationControllerTests {
    @Test
    void previewAndWriteBindTheSameMultipartFieldsAndRejectIncompleteRevision() throws Exception {
        var service = mock(WorkspaceInitializationService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new WorkspaceInitializationController(service)).build();
        var file = new MockMultipartFile("file", "资料.xlsx", BillExchangeService.XLSX, new byte[]{1});
        var form = new WorkspaceInitializationForm("demo.office", "demo.office.travel_project", 4, 71, UUID.randomUUID());
        String base = "/sys/development/app-workspace/";
        for (String action : new String[]{"checkInitialization", "initialize"}) {
            mvc.perform(multipart(base + action).file(file)
                    .param("application", form.application()).param("objectKey", form.objectKey())
                    .param("expectedOrgId", "71").param("publishedVersion", "4")
                    .param("requestId", form.requestId().toString())).andExpect(status().isOk());
        }
        verify(service).preview(form, file);
        verify(service).initialize(form, file);
        mvc.perform(multipart(base + "initialize").file(file)
                .param("application", form.application()).param("objectKey", form.objectKey())
                .param("publishedVersion", "4").param("requestId", form.requestId().toString()))
                .andExpect(status().isBadRequest());
        verifyNoMoreInteractions(service);
    }
}
