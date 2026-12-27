import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useEffect, useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { useBroadcastDraft } from './broadcastDraft';
import { inboxLevelLabels, inboxStatusLabels } from './inboxPresentation';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { inboxAdminApi } from './api';
import { inboxBroadcastAccess } from './permissions';
import { inboxAdminQueryKeys } from './queryKeys';
import type { InboxLevel } from './types';

const InboxMessageEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, billId, operationType } = props;
  const access = usePermissionAccess(inboxBroadcastAccess.prefix);
  const canView = access.can(inboxBroadcastAccess.permissions.detail);
  const canSave = access.can(inboxBroadcastAccess.permissions.save);
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  const {
    isAddNew: isAdd,
    afterSave,
    exit,
  } = useEditSavePostCommit(props, inboxAdminQueryKeys.all);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: inboxAdminQueryKeys.detail(billId),
    queryFn: () => inboxAdminApi.detail(billId!),
    enabled: Boolean(billId) && canView,
  });
  const defaultsQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    // 默认失效时间由服务器按当前时间生成，新增页签各自只初始化一次。
    queryKey: [...inboxAdminQueryKeys.all, 'create-new-data', tabKey],
    staleTime: 'static',
    gcTime: 0,
    queryFn: inboxAdminApi.createNewData,
    enabled: isAdd && canSave,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  useBroadcastDraft(billId, snapshot.editing);
  const detail = snapshot.data;
  const published = Boolean(detailQuery.data && detailQuery.data.status !== 'DRAFT');
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '消息标题',
        dataIndex: 'title',
        type: 'text',
        fullWidth: true,
        rules: [
          { required: true, message: '消息标题不能为空' },
          { max: 200, message: '消息标题不能超过200个字符' },
        ],
      },
      {
        label: '消息级别',
        dataIndex: 'level',
        type: 'select',
        options: Object.entries(inboxLevelLabels).map(([value, label]) => ({ value, label })),
        rules: [{ required: true }],
      },
      {
        label: '失效时间',
        dataIndex: 'expireTime',
        type: 'datetime',
        rules: [{ required: true, message: '失效时间不能为空' }],
      },
      {
        label: '消息正文',
        dataIndex: 'content',
        type: 'textarea',
        fullWidth: true,
        rules: [
          { required: true, message: '消息正文不能为空' },
          { max: 10000, message: '消息正文不能超过10000个字符' },
        ],
      },
      ...(detail && !(snapshot.editing && published)
        ? ([
            { label: '状态', dataIndex: 'status', type: 'readonly' },
            { label: '拟稿人', dataIndex: 'drafterName', type: 'readonly' },
            { label: '发布人', dataIndex: 'senderName', type: 'readonly' },
            { label: '收件人数', dataIndex: 'recipientCount', type: 'readonly' },
            { label: '发布时间', dataIndex: 'publishTime', type: 'readonly' },
            { label: '失败原因', dataIndex: 'errorMessage', type: 'readonly', fullWidth: true },
          ] satisfies EditField[])
        : []),
    ],
    [detail, snapshot.editing, published],
  );
  const initialValues = useMemo(
    () =>
      detail
        ? { ...detail, status: inboxStatusLabels[detail.status] }
        : {
            level: defaultsQuery.data?.level ?? 'NORMAL',
            expireTime: defaultsQuery.data?.expireTime,
          },
    [defaultsQuery.data, detail],
  );
  const save = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) =>
      inboxAdminApi.save({
        id: billId,
        version: detail?.version,
        title: String(values.title).trim(),
        content: String(values.content).trim(),
        level: values.level as InboxLevel,
        expireTime: String(values.expireTime),
      }),
    onSuccess: async (savedId) => {
      if (isAdd && !canView) {
        // 新增和详情独立授权，保存成功后释放表单，不把页签替换成无权访问的详情。
        setSavedWithoutDetail(true);
        await refreshEditQueries(queryClient, [inboxAdminQueryKeys.lists()]);
        feedback.success('草稿已创建');
        return;
      }
      await afterSave(savedId, isAdd ? '草稿已创建' : '草稿已保存');
    },
  });
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [exit, savedWithoutDetail]);
  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAdd ? canSave : canView);
  const accessError =
    access.error ??
    (denied ? new Error(isAdd ? '没有新增消息的权限' : '没有查看消息的权限') : null);
  return (
    <EditPage
      snapshot={snapshot}
      access={inboxBroadcastAccess}
      title="消息发布"
      editable={canSave && !published}
      saveBlocked={!canSave || published}
      notice={
        snapshot.editing && published
          ? {
              key: 'published-draft',
              type: 'warning',
              title: '消息已提交发布，以下未保存的内容仅供复制。请重新打开查看最新记录。',
            }
          : undefined
      }
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues as Record<string, unknown>}
      operationType={operationType ?? OperationType.EDIT}
      closeGuard={{ appNumber, tabKey }}
      loading={access.loading || isInitialQueryPending(detailQuery, defaultsQuery)}
      error={
        accessError ?? getBlockingQueryError(detailQuery) ?? getBlockingQueryError(defaultsQuery)
      }
      onRetry={() =>
        accessError
          ? access.refetch()
          : Promise.all([
              detailQuery.isEnabled && detailQuery.refetch(),
              defaultsQuery.isEnabled && defaultsQuery.refetch(),
            ])
      }
      onSave={async (values) => {
        await save.mutateAsync(values);
      }}
      saving={save.isPending}
      onExit={exit}
    />
  );
};

export default InboxMessageEditPage;
