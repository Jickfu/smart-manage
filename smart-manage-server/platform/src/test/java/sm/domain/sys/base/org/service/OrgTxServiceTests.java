package sm.domain.sys.base.org.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import sm.domain.sys.base.org.mapper.OrgMapper;
import sm.domain.sys.base.org.model.OrgStatusAction;
import sm.domain.sys.base.org.model.OrgType;
import sm.domain.sys.base.org.model.entity.OrgEntity;
import sm.domain.sys.base.org.model.form.OrgSaveForm;
import sm.domain.sys.base.org.model.form.OrgStatusForm;
import sm.domain.sys.base.user.contract.UserAssignmentReader;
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
        when(mapper.selectForUpdate(any())).thenReturn(List.of(organization));
        when(mapper.updateById(organization)).thenReturn(1);

        txService(mapper).changeStatus(status(), OrgStatusAction.ARCHIVE);

        assertFalse(organization.getEnabled());
        assertTrue(organization.getArchived());
        assertNotNull(organization.getArchivedAt());
        verify(mapper).updateById(organization);
    }

    @Test
    void archiveRejectsOrganizationWithUnarchivedDescendant() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity parent = organization(1L, null, false);
        when(mapper.selectForUpdate(any())).thenReturn(List.of(parent));
        when(mapper.hasUnselectedChildren(List.of(1L))).thenReturn(true);

        BizException exception = assertThrows(BizException.class,
                () -> txService(mapper).changeStatus(status(), OrgStatusAction.ARCHIVE));

        assertEquals(ResultEnum.PARAM_ERROR.getCode(), exception.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    @Test
    void unarchiveKeepsOrganizationDisabledAndClearsArchiveTime() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, true);
        organization.setEnabled(false);
        organization.setArchivedAt(java.time.LocalDateTime.now());
        when(mapper.selectByIds(any())).thenReturn(List.of(organization));
        when(mapper.selectForUpdate(any())).thenReturn(List.of(organization));
        when(mapper.updateById(organization)).thenReturn(1);

        txService(mapper).changeStatus(status(), OrgStatusAction.UNARCHIVE);

        assertFalse(organization.getEnabled());
        assertFalse(organization.getArchived());
        assertNull(organization.getArchivedAt());
    }

    @Test
    void saveRejectsStaleVersionBeforeWriting() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity organization = organization(1L, null, false);
        organization.setVersion(2);
        when(mapper.selectById(1L)).thenReturn(organization);
        when(mapper.selectStructure(1L, null, true)).thenReturn(List.of(organization));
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
        when(mapper.selectStructure(1L, null, true)).thenReturn(List.of(root));
        when(mapper.selectNumberOwner(root.getNumber())).thenReturn(root.getId());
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
        when(mapper.selectForUpdate(any())).thenReturn(List.of(organization));
        var assignments = mock(UserAssignmentReader.class);
        when(assignments.hasEnabledPrimaryAssignments(List.of(1L))).thenReturn(true);

        BizException exception = assertThrows(BizException.class,
                () -> new OrgTxService(mapper, new OrgChangePolicy(mapper), assignments)
                        .changeStatus(status(), OrgStatusAction.DISABLE));

        assertEquals(ResultEnum.BILL_STATUS_ERROR.getCode(), exception.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    @Test
    void mixedStatusTargetsRejectDuplicatesAndStaleVersionsBeforeChangingAnyRow() {
        OrgMapper mapper = mock(OrgMapper.class);
        OrgEntity first = organization(1L, null, false);
        OrgEntity second = organization(2L, null, false);
        first.setEnabled(true);
        second.setEnabled(true);
        second.setVersion(1);
        when(mapper.selectForUpdate(any())).thenReturn(List.of(first, second));
        var stale = new OrgStatusForm(List.of(new OrgStatusForm.Item(1L, 0), new OrgStatusForm.Item(2L, 0)));
        var failure = assertThrows(BizException.class, () -> txService(mapper).changeStatus(stale, OrgStatusAction.DISABLE));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), failure.getCode());
        var duplicate = new OrgStatusForm(List.of(new OrgStatusForm.Item(1L, 0), new OrgStatusForm.Item(1L, 0)));
        var malformed = assertThrows(BizException.class, () -> txService(mapper).changeStatus(duplicate, OrgStatusAction.DISABLE));
        assertEquals(ResultEnum.PARAM_ERROR.getCode(), malformed.getCode());
        verify(mapper, never()).updateById(any(OrgEntity.class));
        assertTrue(first.getEnabled());
    }

    @Test
    void aDescriptionOnlyEditLocksJustTheCurrentOrganization() {
        OrgMapper mapper = mock(OrgMapper.class);
        var current = organization(1L, 2L, false);
        when(mapper.selectById(1L)).thenReturn(current);
        when(mapper.selectForUpdate(List.of(1L))).thenReturn(List.of(current));
        when(mapper.updateById(current)).thenReturn(1);
        var form = edit(current);
        form.setDescription("说明");
        txService(mapper).save(form);
        verify(mapper, never()).lockTreeStructure();
        verify(mapper, never()).refreshDescendantPaths(any());
        assertEquals("说明", current.getDescription());
    }

    @Test
    void movingUnderAnotherParentRequiresTheVersionSeenInPreview() {
        OrgMapper mapper = mock(OrgMapper.class);
        var current = organization(1L, null, false);
        var parent = organization(2L, null, false);
        when(mapper.selectById(1L)).thenReturn(current);
        when(mapper.selectStructure(1L, 2L, true)).thenReturn(List.of(current, parent));
        when(mapper.selectNumberOwner(current.getNumber())).thenReturn(current.getId());
        var form = edit(current);
        form.setParentId(2L);
        var missing = assertThrows(BizException.class, () -> txService(mapper).save(form));
        assertEquals(ResultEnum.DATA_CONFLICT.getCode(), missing.getCode());
        assertTrue(missing.getMsg().contains("重新预览"));
        verify(mapper, never()).updateById(any(OrgEntity.class));

        form.setTargetParentVersion(0);
        when(mapper.updateById(current)).thenReturn(1);
        when(mapper.refreshDescendantPaths(current)).thenReturn(true);
        txService(mapper).save(form);
        assertEquals(2L, current.getParentId());
        assertEquals("ORG-2/ORG-1", current.getNumberPath());
    }

    @Test
    void aMoveMustFitBothPathsOfArchivedDescendantsBeforeAnyUpdate() {
        OrgMapper mapper = mock(OrgMapper.class);
        var current = organization(1L, null, false);
        var child = organization(2L, 1L, true);
        var parent = organization(3L, null, false);
        child.setNamePath(current.getNamePath() + "/" + "长名称/".repeat(480) + "末级");
        child.setNumberPath(current.getNumberPath() + "/ORG-2");
        parent.setNamePath("新".repeat(100));
        when(mapper.selectById(1L)).thenReturn(current);
        when(mapper.selectStructure(1L, 3L, true)).thenReturn(List.of(current, child, parent));
        when(mapper.selectNumberOwner(current.getNumber())).thenReturn(current.getId());
        var form = edit(current);
        form.setParentId(3L);
        form.setTargetParentVersion(parent.getVersion());
        var tooLong = assertThrows(BizException.class, () -> txService(mapper).save(form));
        assertTrue(tooLong.getMsg().contains("2000"));
        parent.setNamePath("上级");
        child.setNumberPath(current.getNumberPath() + "/" + "ORG".repeat(663));
        var numberTooLong = assertThrows(BizException.class, () -> txService(mapper).save(form));
        assertTrue(numberTooLong.getMsg().contains("2000"));
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    @Test
    void parentCannotBeSelfOrDescendant() {
        OrgMapper mapper = mock(OrgMapper.class);
        var current = organization(1L, null, false);
        var child = organization(2L, 1L, false);
        child.setNumberPath(current.getNumberPath() + "/ORG-2");
        when(mapper.selectById(1L)).thenReturn(current);
        when(mapper.selectStructure(1L, 1L, true)).thenReturn(List.of(current, child));
        when(mapper.selectStructure(1L, 2L, true)).thenReturn(List.of(current, child));
        when(mapper.selectNumberOwner(current.getNumber())).thenReturn(current.getId());
        var form = edit(current);
        form.setParentId(1L);
        form.setTargetParentVersion(current.getVersion());
        assertThrows(BizException.class, () -> txService(mapper).save(form));
        form.setParentId(2L);
        form.setTargetParentVersion(child.getVersion());
        assertThrows(BizException.class, () -> txService(mapper).save(form));
        verify(mapper, never()).updateById(any(OrgEntity.class));
    }

    private static OrgSaveForm edit(OrgEntity entity) {
        var form = new OrgSaveForm();
        form.setId(entity.getId());
        form.setName(entity.getName());
        form.setNumber(entity.getNumber());
        form.setParentId(entity.getParentId());
        form.setOrgType(entity.getOrgType());
        form.setVersion(entity.getVersion());
        return form;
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
        return new OrgTxService(mapper, new OrgChangePolicy(mapper), mock(UserAssignmentReader.class));
    }

    private static OrgStatusForm status() {
        return new OrgStatusForm(List.of(new OrgStatusForm.Item(1L, 0)));
    }
}
