import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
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
import type { InboxLevel, InboxMessageDetail } from './types';

const InboxMessageEditPage = (props: PageComponentProps) => {
  const { appNumber, tabKey, billId, operationType } = props;
  const {
    isAddNew: isAdd,
    afterSave,
    exit,
  } = useEditSavePostCommit(props, inboxAdminQueryKeys.all);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: inboxAdminQueryKeys.detail(billId),
    queryFn: () => inboxAdminApi.detail(billId!),
    enabled: Boolean(billId),
  });
  const defaultsQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    // 默认失效时间由服务器按当前时间生成，新增页签各自只初始化一次。
    queryKey: [...inboxAdminQueryKeys.all, 'create-new-data', tabKey],
    staleTime: 'static',
    gcTime: 0,
    queryFn: inboxAdminApi.createNewData,
    enabled: isAdd,
  });
  const [editingDetail, setEditingDetail] = useState<InboxMessageDetail>();
  const detail = editingDetail ?? detailQuery.data;
  const published = Boolean(detailQuery.data && detailQuery.data.status !== 'DRAFT');
  const changed =
    editingDetail && detailQuery.data && editingDetail.version !== detailQuery.data.version;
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
        options: [
          { label: '普通', value: 'NORMAL' },
          { label: '重要', value: 'IMPORTANT' },
          { label: '紧急', value: 'URGENT' },
        ],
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
      ...(detail && !(editingDetail && published)
        ? ([
            { label: '状态', dataIndex: 'status', type: 'readonly' },
            { label: '发布人', dataIndex: 'senderName', type: 'readonly' },
            { label: '收件人数', dataIndex: 'recipientCount', type: 'readonly' },
            { label: '发布时间', dataIndex: 'publishTime', type: 'readonly' },
            { label: '失败原因', dataIndex: 'errorMessage', type: 'readonly', fullWidth: true },
          ] satisfies EditField[])
        : []),
    ],
    [detail, editingDetail, published],
  );
  const initialValues = useMemo(
    () =>
      detail
        ? detail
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
      await afterSave(savedId, isAdd ? '草稿已创建' : '草稿已保存');
      setEditingDetail(undefined);
    },
  });
  return (
    <EditPage
      access={inboxBroadcastAccess}
      title="消息发布"
      editable={!published}
      onValuesChange={() => setEditingDetail(detail)}
      notice={
        editingDetail && published
          ? {
              key: 'published-draft',
              type: 'warning',
              title: '消息已提交发布，以下未保存的内容仅供复制。请重新打开查看最新记录。',
            }
          : changed
            ? {
                key: 'changed-draft',
                type: 'warning',
                title: '草稿已发生变化，请保留当前修改后重新打开核对。',
              }
            : undefined
      }
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues as Record<string, unknown>}
      operationType={operationType ?? OperationType.EDIT}
      closeGuard={{ appNumber, tabKey }}
      loading={detailQuery.isLoading || defaultsQuery.isLoading}
      error={
        (getBlockingQueryError(detailQuery) ?? getBlockingQueryError(defaultsQuery)) as Error | null
      }
      onRetry={() =>
        Promise.all([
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
