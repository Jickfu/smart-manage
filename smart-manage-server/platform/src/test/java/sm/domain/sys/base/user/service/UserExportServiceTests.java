package sm.domain.sys.base.user.service;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import sm.domain.sys.base.fileartifact.contract.FileArtifactGateway;
import sm.domain.sys.base.org.contract.OrgReference;
import sm.domain.sys.base.org.contract.OrgReferenceReader;
import sm.domain.sys.base.user.constant.UserExcelSchema;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.mapper.UserRoleMapper;
import sm.domain.sys.base.user.model.Gender;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.domain.sys.base.user.model.form.UserExportForm;
import sm.domain.sys.base.user.model.form.UserSaveForm;
import sm.domain.sys.base.weakpassword.service.PasswordPolicyService;
import sm.system.excel.DataExportLayout;
import sm.system.excel.ExcelWorkbookService;
import sm.system.exception.BizException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
        var service = new UserExportService(users, mock(UserAssignmentLoader.class),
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

    @Test
    void importLayoutRoundTripsAccountPrimaryAssignmentAndLeaderOrderWithoutChangingText() {
        var users = mock(UserMapper.class);
        var user = user(1L, Gender.MALE);
        user.setUsername("-staff");
        user.setNumber("'-staff");
        user.setName("=1+1");
        user.setBirthday(LocalDate.of(2000, 1, 1));
        var page = new Page<UserEntity>(1, 10001);
        page.setRecords(List.of(user));
        page.setTotal(1);
        when(users.selectScopedPage(any(), any(), any(), anyBoolean(), any(), any())).thenReturn(page);
        var assignments = mock(UserAssignmentMapper.class);
        when(assignments.selectList(any())).thenReturn(List.of(
                assignment(10L, "助理", false, false), assignment(20L, "经理:研发;%3A", true, true)));
        var orgs = mock(OrgReferenceReader.class);
        var hq = organization(10L, "HQ");
        var research = organization(20L, "HQ:RD");
        when(orgs.findByIds(any())).thenReturn(Map.of(10L, hq, 20L, research));
        var artifacts = mock(FileArtifactGateway.class);
        var excel = new ExcelWorkbookService();
        var form = new UserExportForm();
        form.setLayout(DataExportLayout.IMPORT_TEMPLATE);
        new UserExportService(users, new UserAssignmentLoader(assignments, orgs), orgs, excel, artifacts).export(form);
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());

        var headers = UserExcelSchema.IMPORT_HEADERS;
        var row = excel.read(bytes.getValue(), headers).getFirst().values();
        assertEquals("-staff", row.get(headers.get(0)));
        assertEquals("=1+1", row.get(headers.get(1)));
        assertEquals("'-staff", row.get(headers.get(2)));
        assertEquals("2000-01-01", row.get(headers.get(6)));
        assertEquals("是;否", row.get(headers.get(8)));
        var parsed = UserAssignmentExcel.parse(row, Map.of("HQ", hq, "HQ:RD", research));
        assertThat(parsed).hasSize(2);
        assertEquals(20L, parsed.getFirst().getOrgId());
        assertEquals("经理:研发;%3A", parsed.getFirst().getPosition());
        assertEquals(true, parsed.getFirst().getIsPrimary());
        assertEquals(true, parsed.getFirst().getIsOrgLeader());
        assertEquals(10L, parsed.getLast().getOrgId());
        assertEquals(false, parsed.getLast().getIsPrimary());
        assertEquals(false, parsed.getLast().getIsOrgLeader());
    }

    @Test
    void importCanSetOrClearLeadersAndRetainsBlankFlagsByOrgWithoutDeletingRoles() {
        var users = mock(UserMapper.class);
        var user = user(1L, Gender.MALE);
        user.setVersion(1);
        when(users.selectById(1L)).thenReturn(user);
        when(users.updateById(any(UserEntity.class))).thenReturn(1);
        var roles = mock(UserRoleMapper.class);
        var assignments = mock(UserAssignmentMapper.class);
        when(assignments.selectList(any())).thenReturn(List.of(
                assignment(10L, "原职", true, true), assignment(20L, "原职", false, true),
                assignment(30L, "原职", false, false)));
        when(assignments.insert(any(UserAssignmentEntity.class))).thenReturn(1);
        var orgs = mock(OrgReferenceReader.class);

        var writer = new UserWriter(users, roles, assignments, orgs, mock(PasswordPolicyService.class));
        var headers = UserExcelSchema.IMPORT_HEADERS;
        var byNumber = Map.of("HQ", organization(10L, "HQ"), "RD", organization(20L, "RD"),
                "QA", organization(30L, "QA"), "NEW", organization(40L, "NEW"));
        var form = new UserSaveForm();
        form.setId(1L);
        form.setVersion(1);
        form.setUsername(user.getUsername());
        form.setName(user.getName());
        form.setNumber("N01");
        form.setAssignments(UserAssignmentExcel.parse(Map.of(headers.get(7), "RD:经理;HQ:助理;QA:组长;NEW:职员",
                headers.get(8), ";否;是;"), byNumber));
        when(orgs.lockForAssignment(any())).thenReturn(byNumber.values().stream()
                .collect(java.util.stream.Collectors.toMap(OrgReference::id, item -> item)));
        writer.saveBatch(List.of(form), byNumber);

        var inserted = ArgumentCaptor.forClass(UserAssignmentEntity.class);
        verify(assignments, times(4)).insert(inserted.capture());
        assertThat(inserted.getAllValues()).extracting(UserAssignmentEntity::getOrgId).containsExactly(20L, 10L, 30L, 40L);
        assertThat(inserted.getAllValues()).extracting(UserAssignmentEntity::getIsOrgLeader).containsExactly(true, false, true, false);
        verifyNoInteractions(roles);
        verify(users, never()).revokeCredentialsAfterAssignmentRemoval(1L);
        assertThat(UserAssignmentExcel.parse(Map.of(headers.get(7), "HQ:经理", headers.get(8), ""), byNumber).getFirst().getIsOrgLeader()).isNull();
        assertThat(UserAssignmentExcel.parse(Map.of(headers.get(7), "", headers.get(8), ""), byNumber)).isEmpty();
        for (String flags : List.of("是", "是;未知", "否;是;否")) {
            assertThrows(BizException.class, () -> UserAssignmentExcel.parse(
                    Map.of(headers.get(7), "HQ:经理;RD:助理", headers.get(8), flags), byNumber));
        }
    }

    @Test
    void reimportSkipsWholeUsersAndExplainsReservedAndUnavailableRows() {
        var users = mock(UserMapper.class);
        var administrator = user(1L, Gender.MALE);
        administrator.setUsername("administrator");
        var page = new Page<UserEntity>(1, 10_001);
        page.setRecords(List.of(administrator, user(2L, null), user(3L, null)));
        page.setTotal(3);
        when(users.selectScopedPage(any(), any(), any(), anyBoolean(), any(), any())).thenReturn(page);
        var unavailable = new sm.domain.sys.base.user.model.vo.UserAssignmentVO();
        unavailable.setEnabled(false);
        var assignments = mock(UserAssignmentLoader.class);
        when(assignments.findByUserIds(any(), any())).thenReturn(Map.of(2L, List.of(unavailable)));
        var artifacts = mock(FileArtifactGateway.class);
        var excel = new ExcelWorkbookService();
        var service = new UserExportService(users, assignments, mock(OrgReferenceReader.class), excel, artifacts);
        var form = new UserExportForm();
        form.setLayout(DataExportLayout.IMPORT_TEMPLATE);
        var result = service.export(form);
        assertThat(result.warning()).contains("管理员 1 人", "停用或封存任职的用户 1 人");
        var bytes = ArgumentCaptor.forClass(byte[].class);
        verify(artifacts).create(any(), any(), any(), bytes.capture(), any(), any());
        var rows = excel.read(bytes.getValue(), UserExcelSchema.IMPORT_HEADERS);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().values().get(UserExcelSchema.IMPORT_HEADERS.getFirst())).isEqualTo("test-3");
        page.setRecords(List.of(administrator));
        assertThat(assertThrows(BizException.class, () -> service.export(form))).hasMessageContaining("没有可回导的用户");
    }

    @Test
    void exportRetainsThePreviousDownloadContract() {
        var artifact = new sm.domain.sys.base.fileartifact.contract.FileArtifactReference(
                9L, "用户.xlsx", java.time.LocalDateTime.now().plusDays(1));
        var result = new sm.domain.sys.base.user.model.vo.UserExportResultVO(artifact, "已排除管理员");
        var json = tools.jackson.databind.json.JsonMapper.builder().build().valueToTree(result);
        assertThat(json.get("id").asLong()).isEqualTo(9L);
        assertThat(json.get("originalName").asString()).isEqualTo("用户.xlsx");
        assertThat(json.get("warning").asString()).isEqualTo("已排除管理员");
    }

    private OrgReference organization(Long id, String number) {
        return new OrgReference(id, null, number, number, number, number, "COMPANY", true, false);
    }

    private UserAssignmentEntity assignment(Long orgId, String position, boolean primary, boolean leader) {
        var item = new UserAssignmentEntity();
        item.setUserId(1L);
        item.setOrgId(orgId);
        item.setPosition(position);
        item.setIsPrimary(primary);
        item.setIsOrgLeader(leader);
        return item;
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
