import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useEffect, useMemo, useRef, useState } from 'react';
import { DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import dayjs from 'dayjs';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import { userApi } from './api';
import { userAccess } from './permissions';
import { userQueryKeys } from './queryKeys';
import { UserProfileFields } from './UserProfileFields';
import { UserAssignmentTable } from './UserAssignmentTable';
import { resolveSensitiveContactUpdate } from './sensitiveContact';
import type { UserAssignmentTableRef } from './UserAssignmentTable';
import type { PageComponentProps } from '@/domain/common/page/types';
import type { UserAssignmentVO, UserDetailVO } from './types';
import type { OrgRefRecord } from '@/domain/sys/base/org/refSelector/useOrgRefSelector';
import './UserEditPage.css';

const UserEditPage = (props: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const assignmentTableRef = useRef<UserAssignmentTableRef>(null);
  const [hasSelectedAssignments, setHasSelectedAssignments] = useState(false);
  const [profileRevision, setProfileRevision] = useState(0);
  const [avatarUpload, setAvatarUpload] = useState<{ detail?: UserDetailVO }>();
  const queryClient = useQueryClient();
  const {
    can,
    loading: permissionLoading,
    error: permissionError,
    dataUpdatedAt: permissionsUpdatedAt,
    refetch: refetchPermissions,
  } = usePermissionAccess(userAccess.prefix);
  const canView = can(userAccess.permissions.detail);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    userQueryKeys.all,
    canView,
  );
  const canReadSensitive = can(userAccess.permissions.readSensitive);
  const { appNumber, tabKey, operationType = OperationType.EDIT, billId } = props;
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: userQueryKeys.detail(billId),
    queryFn: () => userApi.detail(billId!),
    enabled: Boolean(billId) && canView,
  });
  // 上传期间的其他编辑也基于选图时的详情。单独上传失败时释放这份临时快照，不产生草稿。
  const snapshot = useEditSnapshot(avatarUpload?.detail ?? detailQuery.data);
  const detail = snapshot.data;
  // 普通维护入口只读展示保留账号，个人资料由独立入口维护。
  const canSave = can(userAccess.permissions.save) && detail?.username !== 'administrator';
  // 权限复核失败时没有可用的旧授权。即使 can() 和脱敏标记恰好都为 false，也必须允许重试。
  const denied = !permissionLoading && !(isAddNew ? canSave : canView);
  const permissionFailure =
    getBlockingQueryError({ data: undefined, error: permissionError }) ??
    (denied ? new Error(isAddNew ? '没有新增用户的权限' : '没有查看用户的权限') : null);
  // 权限和详情可按任一顺序刷新。草稿一旦与任一来源不符，本次编辑不再恢复旧联系方式。
  const accessMismatch = Boolean(
    detail &&
    (permissionFailure ||
      detail.canReadSensitive !== canReadSensitive ||
      detail.canReadSensitive !== detailQuery.data?.canReadSensitive),
  );
  const [contactDraftInvalid, setContactDraftInvalid] = useState(false);
  if (contactDraftInvalid && !snapshot.editing) setContactDraftInvalid(false);
  if (snapshot.editing && accessMismatch && !contactDraftInvalid) setContactDraftInvalid(true);
  const contactAccessChanged = accessMismatch || contactDraftInvalid;
  // 权限可缓存五分钟。新详情与旧权限不符时只复核一次，不反复刷新或改写草稿。
  const recheckAccess =
    !permissionError &&
    canView &&
    !snapshot.editing &&
    accessMismatch &&
    detailQuery.isFetchedAfterMount &&
    detailQuery.isSuccess &&
    detailQuery.dataUpdatedAt >= permissionsUpdatedAt;
  useEffect(() => {
    if (recheckAccess) void refetchPermissions({ cancelRefetch: false });
  }, [recheckAccess, refetchPermissions]);
  const initialValues = useMemo(
    () =>
      detail
        ? {
            username: detail.username,
            name: detail.name,
            number: detail.number,
            gender: detail.gender,
            birthday: detail.birthday ? parseBeijingTime(detail.birthday, DATE_FORMAT) : undefined,
            email: contactAccessChanged ? '' : (detail.email ?? ''),
            phone: contactAccessChanged ? '' : (detail.phone ?? ''),
            emailChanged: 'false',
            phoneChanged: 'false',
            avatar: detail.avatar ?? '',
            avatarAttachmentId: detail.avatarAttachmentId,
            avatarUploadSessionId: undefined,
            assignments: detail.assignments ?? [],
          }
        : { assignments: [] },
    [detail, contactAccessChanged],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      return userApi.save({
        id: billId ?? undefined,
        version: detail?.version,
        username: String(values.username).trim(),
        password: (values.password as string) || undefined,
        name: String(values.name).trim(),
        number: String(values.number).trim(),
        gender: values.gender as 'MALE' | 'FEMALE' | undefined,
        birthday: values.birthday
          ? dayjs(values.birthday as dayjs.ConfigType).format('YYYY-MM-DD')
          : undefined,
        email: contactAccessChanged
          ? undefined
          : resolveSensitiveContactUpdate(values.email, {
              isAddNew,
              canReadSensitive,
              changed: canReadSensitive
                ? values.email !== (detail?.email ?? '')
                : values.emailChanged === 'true',
            }),
        phone: contactAccessChanged
          ? undefined
          : resolveSensitiveContactUpdate(values.phone, {
              isAddNew,
              canReadSensitive,
              changed: canReadSensitive
                ? values.phone !== (detail?.phone ?? '')
                : values.phoneChanged === 'true',
            }),
        avatarAttachmentId: values.avatarAttachmentId as string | undefined,
        attachmentUploadSessions:
          values.avatarAttachmentId && values.avatarUploadSessionId
            ? {
                [String(values.avatarAttachmentId)]: String(values.avatarUploadSessionId),
              }
            : {},
        assignments: (
          (values.assignments as (UserAssignmentVO & { org?: OrgRefRecord })[] | undefined) ?? []
        ).map(({ org, position, isOrgLeader, isPrimary }) => ({
          position,
          isOrgLeader,
          isPrimary,
          orgId: org!.id,
        })),
      });
    },
    onSuccess: async (savedId) => {
      // 保存已提交，旧详情不再是有效缓存。重读失败时只能重试，不能恢复旧版本和省略的联系方式。
      if (billId) {
        void queryClient.resetQueries({ queryKey: userQueryKeys.detail(billId), exact: true });
      }
      await afterSave(savedId);
    },
  });
  if (savedWithoutDetail) return null;
  return (
    <EditPage
      snapshot={snapshot}
      access={userAccess}
      title="用户"
      notice={
        !canSave && snapshot.editing
          ? {
              key: 'user-save-revoked',
              type: 'warning',
              title: '当前没有保存权限，草稿已保留，页面已切换为只读。',
            }
          : undefined
      }
      sections={[
        {
          key: 'basic',
          label: '基本信息',
          content: (editable) =>
            (isAddNew || detail) && (
              <UserProfileFields
                editable={editable}
                isAddNew={isAddNew}
                canReadSensitive={canReadSensitive}
                contactAccessChanged={contactAccessChanged}
                onRecheckContact={
                  !snapshot.editing && accessMismatch
                    ? () => {
                        void refetchPermissions({ cancelRefetch: false });
                        if (detailQuery.isEnabled) void detailQuery.refetch();
                      }
                    : undefined
                }
                avatarUploading={Boolean(avatarUpload)}
                onProfileChange={() => {
                  // 上传成功与解除上传状态会一起渲染，须先绑定原详情，再交给模板记录脏状态。
                  snapshot.capture();
                  setProfileRevision((revision) => revision + 1);
                }}
                onUploadingChange={(uploading) =>
                  setAvatarUpload(uploading ? { detail: detailQuery.data } : undefined)
                }
              />
            ),
        },
        {
          key: 'assignments',
          label: '部门信息',
          content: (editable) => (
            <UserAssignmentTable
              ref={assignmentTableRef}
              editable={editable}
              onSelectionChange={setHasSelectedAssignments}
            />
          ),
          extra: (editable) =>
            editable ? (
              <div className="sm-user-assignment-actions">
                <EditSectionActionButton onClick={() => assignmentTableRef.current?.add()}>
                  新增
                </EditSectionActionButton>
                <EditSectionActionButton
                  danger
                  disabled={!hasSelectedAssignments}
                  onClick={() => assignmentTableRef.current?.removeSelected()}
                >
                  删除
                </EditSectionActionButton>
              </div>
            ) : undefined,
        },
      ]}
      initialValues={initialValues}
      operationType={canSave ? operationType : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      dirtyRevision={profileRevision}
      saveBlocked={!canSave || Boolean(avatarUpload)}
      loading={permissionLoading || (!isAddNew && !detailQuery.data)}
      editable={isAddNew || Boolean(detailQuery.data)}
      error={permissionFailure ?? getBlockingQueryError(detailQuery)}
      onRetry={() => {
        if (permissionFailure) void refetchPermissions({ cancelRefetch: false });
        else if (detailQuery.isEnabled) void detailQuery.refetch();
      }}
      onSave={async (values) => {
        // 直接更换部门与删除任职的后果相同。按最终组织差集确认，删除后又加回无需告警。
        const retained = new Set(
          ((values.assignments ?? []) as UserAssignmentVO[]).map((item) => item.org.id),
        );
        const removed = detail?.assignments.filter((item) => !retained.has(item.org.id)) ?? [];
        if (
          removed.length &&
          !(await confirmOperation({
            type: 'destructive',
            title: '确认移除原任职',
            description: `保存后将移除${removed.map((item) => item.orgNamePath || item.org.name).join('、')}的任职，清除对应组织的手工角色，并使该用户原登录会话失效。是否继续？`,
            confirmText: '确认保存',
            cancelText: '取消',
          }))
        )
          return false;
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
};

export default UserEditPage;
