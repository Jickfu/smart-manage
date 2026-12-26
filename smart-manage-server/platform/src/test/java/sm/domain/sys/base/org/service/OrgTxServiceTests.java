package sm.domain.sys.base.org.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.entity.OrgEntity;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.user.mapper.UserAssignmentMapper;
import sm.domain.sys.base.user.mapper.UserMapper;
import sm.domain.sys.base.user.model.entity.UserAssignmentEntity;
import sm.domain.sys.base.user.model.entity.UserEntity;
import sm.system.exception.BizException;
import sm.system.response.ResultEnum;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OrgTxServiceTests {

    @Test
    void archiveDisablesOrganizationAndRecordsArchiveTime() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, false);
        organization.setEnabled(true);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(organization));
        when(mapper.selectList(null)).thenReturn(List.of(organization));
        when(mapper.updateById(organization)).thenReturn(1);

        txService(mapper).archive(List.of(1L));

        assertFalse(organization.getEnabled());
        assertTrue(organization.getArchived());
        assertNotNull(organization.getArchivedAt());
        verify(mapper).updateById(organization);
    }

    @Test
    void archiveRejectsOrganizationWithUnarchivedDescendant() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity parent = organization(1L, null, false);
        OrgEntity child = organization(2L, 1L, false);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(parent));
        when(mapper.selectList(null)).thenReturn(List.of(parent, child));

        BizException exception = assertThrows(BizException.class,
                () -> txService(mapper).archive(List.of(1L)));

        assertEquals(ResultEnum.PARAM_ERROR.getCode(), exception.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    @Test
    void unarchiveKeepsOrganizationDisabledAndClearsArchiveTime() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, true);
        organization.setEnabled(false);
        organization.setArchivedAt(java.time.LocalDateTime.now());
        when(mapper.selectByIds(List.of(1L))).thenReturn(List.of(organization));
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(organization));
        when(mapper.updateById(organization)).thenReturn(1);

        txService(mapper).unarchive(List.of(1L));

        assertFalse(organization.getEnabled());
        assertFalse(organization.getArchived());
        assertNull(organization.getArchivedAt());
    }

    @Test
    void saveRejectsStaleVersionBeforeWriting() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, false);
        organization.setVersion(2);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(organization));
        OrgSaveForm form = new OrgSaveForm();
        form.setId(1L);
        form.setVersion(1);
        form.setNumber("ORG");
        form.setName("组织");
        form.setOrgType(OrgType.COMPANY);

        BizException exception = assertThrows(BizException.class,
                () -> txService(mapper).save(form));

        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    @Test
    void renameRefreshesOnlyDescendantPathsInOneStatementAndRejectsPartialUpdates() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity root = organization(1L, null, false);
        when(mapper.selectById(1L)).thenReturn(root);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(root));
        when(mapper.updateById(root)).thenReturn(1);
        when(mapper.refreshDescendantPaths(root)).thenReturn(false);
        OrgSaveForm form = new OrgSaveForm();
        form.setId(1L);
        form.setVersion(0);
        form.setNumber(root.getNumber());
        form.setName("新总部");
        form.setOrgType(OrgType.COMPANY);

        BizException exception = assertThrows(BizException.class, () -> txService(mapper).save(form));

        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), exception.getCode());
        verify(mapper).refreshDescendantPaths(root);
        verify(mapper, never()).selectList(null);
        verify(mapper).updateById(any(OrgEntity.class));
    }

    @Test
    void disableRejectsOrganizationUsedByEnabledPrimaryUser() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, false);
        organization.setEnabled(true);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(organization));
        UserAssignmentMapper assignmentMapper = mock(UserAssignmentMapper.class);
        UserAssignmentEntity assignment = new UserAssignmentEntity();
        assignment.setUserId(10L);
        when(assignmentMapper.selectList(any())).thenReturn(List.of(assignment));
        UserMapper userMapper = mock(UserMapper.class);
        UserEntity user = new UserEntity();
        user.setEnabled(true);
        when(userMapper.selectByIds(List.of(10L))).thenReturn(List.of(user));

        BizException exception = assertThrows(BizException.class,
                () -> new OrgTxService(mapper,
                        new sm.domain.sys.base.user.service.UserAssignmentReferenceService(
                                assignmentMapper, userMapper))
                        .updateEnabled(List.of(1L), false));

        assertEquals(ResultEnum.BILL_STATUS_ERROR.getCode(), exception.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    private static OrgEntity organization(Long id, Long parentId, boolean archived) {
        OrgEntity organization = new OrgEntity();
        organization.setId(id);
        organization.setParentId(parentId);
        organization.setNumber("ORG-" + id);
        organization.setName("组织" + id);
        organization.setNumberPath("ORG-" + id);
        organization.setNamePath("组织" + id);
        organization.setOrgType(OrgType.COMPANY);
        organization.setArchived(archived);
        organization.setVersion(0);
        return organization;
    }

    private static OrgTxService txService(OrgMapper mapper) {
        return new OrgTxService(mapper,
                new sm.domain.sys.base.user.service.UserAssignmentReferenceService(
                        mock(UserAssignmentMapper.class), mock(UserMapper.class)));
    }
}
