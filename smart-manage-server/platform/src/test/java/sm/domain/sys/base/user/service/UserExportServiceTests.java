package sm.domain.sys.base.user.service;

import java.util.List;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.Gender;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserExportForm;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserExportServiceTests {
    @ParameterizedTest
    @EnumSource(DataExportLayout.class)
    void bothWorkbooksUseStableGenderCodesAndAllowMissingGender(DataExportLayout layout) {
        var users = mock(UserMapper.class);
        var page = new Page<UserEntity>(1, 10001);
        page.setRecords(List.of(user(1L, Gender.MALE), user(2L, Gender.FEMALE), user(3L, null)));
        page.setTotal(3);
        when(users.selectScopedPage(any(), any(), any(), anyBoolean(), any(), any())).thenReturn(page);
        var artifacts = mock(FileArtifactGateway.class);
        var excel = new ExcelWorkbookService();
        var service = new UserExportService(users, mock(UserAssignmentMapper.class),
                mock(OrgReferenceReader.class), excel, artifacts);
        var form = new UserExportForm();
        form.setLayout(layout);
        service.export(form);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());
        var headers = layout == DataExportLayout.IMPORT_TEMPLATE ? UserExcelSchema.IMPORT_HEADERS : UserExcelSchema.EXPORT_HEADERS;
        var rows = excel.read(bytes.getValue(), headers);
        assertEquals(List.of("MALE", "FEMALE", ""), rows.stream().map(row -> row.values().get(headers.get(5))).toList());
    }

    private UserEntity user(Long id, Gender gender) {
        var user = new UserEntity();
        user.setId(id);
        user.setUsername("test-" + id);
        user.setName("测试" + id);
        user.setGender(gender);
        return user;
    }
}
