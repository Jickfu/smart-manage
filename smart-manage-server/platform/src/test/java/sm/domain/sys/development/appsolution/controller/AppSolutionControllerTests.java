package sm.domain.sys.development.appsolution.controller;

import org.junit.jupiter.api.Test;

import sm.domain.sys.development.appsolution.model.form.SolutionDownloadForm;
import sm.domain.sys.development.appsolution.model.vo.SolutionDownloadVO;
import sm.domain.sys.development.appsolution.service.AppSolutionService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AppSolutionControllerTests {
    @Test
    void downloadReturnsOriginalZipAsNonCacheableAttachment() {
        var service = mock(AppSolutionService.class);
        var request = new SolutionDownloadForm(1L, "1.0.0");
        var zip = new SolutionDownloadVO("travel-1.0.0.zip", new byte[]{80, 75, 3, 4});
        when(service.download(request)).thenReturn(zip);

        var response = new AppSolutionController(service, null).download(request);

        assertThat(response.getHeaders().getContentType().toString()).isEqualTo("application/zip");
        assertThat(response.getHeaders().getContentDisposition().isAttachment()).isTrue();
        assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo(zip.filename());
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isEqualTo(zip.content());
    }
}
