import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useRef } from 'react';
import type { FormInstance } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { emailApi } from './api';
import { accountAccess } from './permissions';
import { emailAccountQueryKeys } from './queryKeys';
import type { AccountForm } from './types';

const EmailAccountEditPage = (props: PageComponentProps) => {
  const { afterSave, exit } = useEditSavePostCommit(props, emailAccountQueryKeys.all);
  const { appNumber, tabKey, billId, operationType } = props;
  const detailQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: emailAccountQueryKeys.detail(billId),
    queryFn: () => emailApi.accountDetail(billId!),
    enabled: !!billId,
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = snapshot.data;
  const basicFields = useMemo<EditField[]>(
    () => [
      {
        label: '账号编码',
        dataIndex: 'number',
        type: 'text',
        rules: [{ required: true, message: '账号编码不能为空' }],
      },
      {
        label: '账号名称',
        dataIndex: 'name',
        type: 'text',
        rules: [{ required: true, message: '账号名称不能为空' }],
      },
      { label: '描述', dataIndex: 'description', type: 'textarea', fullWidth: true },
    ],
    [],
  );
  const emailFields = useMemo<EditField[]>(
    () => [
      {
        label: '安全模式',
        dataIndex: 'securityMode',
        type: 'select',
        options: [
          { label: '无加密', value: 'NONE' },
          { label: 'STARTTLS', value: 'STARTTLS' },
          { label: 'SSL/TLS', value: 'SSL_TLS' },
        ],
        rules: [{ required: true }],
      },
      { label: 'SMTP 主机', dataIndex: 'host', type: 'text', rules: [{ required: true }] },
      { label: '端口', dataIndex: 'port', type: 'number', rules: [{ required: true }] },
      { label: '登录用户名', dataIndex: 'username', type: 'text', rules: [{ required: true }] },
      {
        label: '密码/授权码',
        dataIndex: 'password',
        type: 'password',
        placeholder: detail?.passwordConfigured
          ? '更改主机或登录用户名时必须重填'
          : '首次保存必须填写',
        tooltip: '主机和登录用户名未变时，留空保留原凭据。已入队的邮件将使用最新账号配置。',
        rules: [
          ({ getFieldValue }) => ({
            validator: async (_, value) => {
              if (String(value ?? '').trim()) return;
              if (!detail?.passwordConfigured) throw new Error('密码或授权码不能为空');
              if (
                detail.host.toLowerCase() !== String(getFieldValue('host')).trim().toLowerCase() ||
                detail.username !== String(getFieldValue('username')).trim()
              ) {
                throw new Error('更改主机或登录用户名后，请重新填写密码或授权码');
              }
            },
          }),
        ],
      },
      {
        label: '发件地址',
        dataIndex: 'fromAddress',
        type: 'text',
        rules: [{ required: true }, { type: 'email', message: '邮箱格式不正确' }],
      },
      { label: '发件人名称', dataIndex: 'fromName', type: 'text' },
      {
        label: 'Reply-To',
        dataIndex: 'replyTo',
        type: 'text',
        rules: [{ type: 'email', message: '邮箱格式不正确' }],
      },
      {
        label: '连接超时（毫秒）',
        dataIndex: 'connectionTimeoutMs',
        type: 'number',
        rules: [{ required: true }],
      },
      {
        label: '读取超时（毫秒）',
        dataIndex: 'readTimeoutMs',
        type: 'number',
        rules: [{ required: true }],
      },
      { label: '全局默认', dataIndex: 'defaultAccount', type: 'switch' },
      { label: '允许手工选择', dataIndex: 'allowManual', type: 'switch' },
    ],
    [detail],
  );
  const initialValues = useMemo(
    () =>
      detail
        ? { ...detail, password: '' }
        : {
            port: 587,
            securityMode: 'STARTTLS',
            defaultAccount: false,
            allowManual: true,
            connectionTimeoutMs: 10000,
            readTimeoutMs: 10000,
          },
    [detail],
  );
  // TanStack Query 会在页面关闭后保留命令参数。凭据仅在本次调用期间由表单交给请求。
  const submitting = useRef<AccountForm | null>(null);
  const formRef = useRef<FormInstance | null>(null);
  const save = useCommandMutation({
    networkMode: 'always',
    retry: false,
    mutationFn: async () => {
      const payload = submitting.current;
      submitting.current = null;
      if (!payload) throw new Error('请重新提交发信账号');
      return emailApi.accountSave(payload);
    },
    onSuccess: (savedId) => afterSave(savedId),
  });
  return (
    <EditPage
      snapshot={snapshot}
      access={accountAccess}
      title="发信账号"
      sections={[
        {
          key: 'basic',
          label: '基本信息',
          content: (editable) => <EditFormFields fields={basicFields} editable={editable} />,
        },
        {
          key: 'email-config',
          label: '邮箱配置',
          content: (editable) => <EditFormFields fields={emailFields} editable={editable} />,
        },
      ]}
      initialValues={initialValues}
      operationType={operationType ?? OperationType.EDIT}
      closeGuard={{ appNumber, tabKey }}
      loading={isInitialQueryPending(detailQuery)}
      error={getBlockingQueryError(detailQuery) as Error | null}
      onRetry={() => detailQuery.refetch()}
      onValuesChange={(_changed, _all, form) => {
        formRef.current = form;
      }}
      onSave={async (values) => {
        submitting.current = {
          ...values,
          id: billId,
          version: detail?.version,
          password: String(values.password ?? '').trim() || undefined,
        } as AccountForm;
        try {
          await save.mutateAsync();
          formRef.current?.setFieldValue('password', '');
        } finally {
          submitting.current = null;
        }
      }}
      saving={save.isPending}
      onExit={exit}
    />
  );
};
export default EmailAccountEditPage;
