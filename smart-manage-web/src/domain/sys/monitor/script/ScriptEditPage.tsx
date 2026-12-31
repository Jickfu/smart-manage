import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useMemo } from 'react';
import { Form } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { scriptApi } from './api';
import { scriptAccess } from './permissions';
import { scriptQueryKeys } from './queryKeys';
import ScriptEditor from '@/domain/common/component/script/ScriptEditor';
import './scriptConsole.css';

const fields: EditField[] = [
  {
    label: '编码',
    dataIndex: 'number',
    type: 'text',
    rules: [{ required: true, message: '编码不能为空' }],
  },
  {
    label: '名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, message: '名称不能为空' }],
  },
  { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
  { label: '创建时间', dataIndex: 'createTime', type: 'readonly' },
  { label: '更新时间', dataIndex: 'updateTime', type: 'readonly' },
];

export default function ScriptEditPage(props: PageComponentProps) {
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, scriptQueryKeys.all);
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: isAddNew ? scriptQueryKeys.createNewData() : scriptQueryKeys.detail(props.billId),
    queryFn: () => (isAddNew ? scriptApi.createNewData() : scriptApi.detail(props.billId!)),
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const initialValues = useMemo(
    () => ({
      number: detail?.number ?? '',
      name: detail?.name ?? '',
      description: detail?.description ?? '',
      content: detail?.content ?? '',
      createTime: detail?.createTime ?? '',
      updateTime: detail?.updateTime ?? '',
    }),
    [detail],
  );
  const saveMutation = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const name = String(values.name).trim();
      return scriptApi.save({
        id: props.billId,
        version: detail?.version,
        number: String(values.number).trim(),
        name,
        description: String(values.description ?? ''),
        content: String(values.content ?? ''),
      });
    },
    onSuccess: (savedId) => afterSave(savedId),
  });
  return (
    <EditPage
      snapshot={snapshot}
      title="脚本"
      access={scriptAccess}
      sections={[
        {
          key: 'basic',
          label: '基本信息',
          content: (editable) => <EditFormFields fields={fields} editable={editable} />,
        },
        {
          key: 'script-content',
          label: '脚本内容',
          content: (editable) => (
            <Form.Item
              name="content"
              label="JavaScript"
              rules={[{ required: true, message: '脚本内容不能为空' }]}
            >
              <ScriptEditor disabled={!editable} className="sm-script-edit-code" />
            </Form.Item>
          ),
        },
      ]}
      initialValues={initialValues}
      operationType={props.operationType ?? OperationType.EDIT}
      closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
      loading={detailQuery.isPending}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      onSave={async (values) => {
        await saveMutation.mutateAsync(values);
      }}
      saving={saveMutation.isPending}
      onExit={exit}
    />
  );
}
