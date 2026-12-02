import { forwardRef, useImperativeHandle, useState } from 'react';
import type { Key } from 'react';
import { Alert, Button, Form, Tag, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { useQueryClient } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { openApiPlatformApi } from './api';
import { openApiQueryKeys } from './queryKeys';
import type { OneTimeCredential, OpenApiApplication, OpenApiCredential } from './types';

export interface OpenApiCredentialSectionRef {
  create: () => void;
  toggleSelected: () => void;
}

interface Props {
  application?: OpenApiApplication;
  editable: boolean;
  onSelectionChange: (credential?: OpenApiCredential) => void;
}

interface CredentialFormValues {
  name: string;
  expiresAt?: string;
}

const credentialFields: EditField[] = [
  {
    label: '凭据名称',
    dataIndex: 'name',
    type: 'text',
    rules: [{ required: true, message: '凭据名称不能为空' }],
  },
  { label: '过期时间', dataIndex: 'expiresAt', type: 'datetime' },
];

const OpenApiCredentialSection = forwardRef<OpenApiCredentialSectionRef, Props>(
  function OpenApiCredentialSection({ application, editable, onSelectionChange }, ref) {
    const [modalOpen, setModalOpen] = useState(false);
    const [secret, setSecret] = useState<OneTimeCredential>();
    const [selectedKeys, setSelectedKeys] = useState<Key[]>([]);
    const [form] = Form.useForm<CredentialFormValues>();
    const queryClient = useQueryClient();
    const feedback = useOperationFeedback();
    const selected =
      selectedKeys.length === 1
        ? application?.credentials?.find((credential) => credential.id === selectedKeys[0])
        : undefined;
    const createCredential = useCommandMutation({
      mutationFn: (values: CredentialFormValues & { applicationId: string }) =>
        openApiPlatformApi.credentialCreate({
          applicationId: values.applicationId,
          name: String(values.name).trim(),
          // 日期字段已在 EditFormFields 中按后端日期时间契约规范化。
          expiresAt: values.expiresAt,
        }),
      onSuccess: async (credential, values) => {
        setModalOpen(false);
        form.resetFields();
        setSecret(credential);
        await queryClient.invalidateQueries({
          queryKey: openApiQueryKeys.applicationDetail(values.applicationId),
        });
        feedback.success(
          credential.encryptionAlgorithm === 'NONE'
            ? '凭据创建成功，请立即安全保存签名密钥'
            : '凭据创建成功，请立即安全保存三个密钥',
        );
      },
    });
    const toggleCredential = useCommandMutation({
      mutationFn: () =>
        openApiPlatformApi.credentialEnable({
          id: selected!.id,
          version: selected!.version,
          enabled: !selected!.enabled,
        }),
      onSuccess: async () => {
        setSelectedKeys([]);
        onSelectionChange(undefined);
        await queryClient.invalidateQueries({
          queryKey: openApiQueryKeys.applicationDetail(application?.id),
        });
        feedback.success('凭据状态更新成功');
      },
    });
    useImperativeHandle(ref, () => ({
      create: () => application && editable && setModalOpen(true),
      toggleSelected: () => selected && toggleCredential.mutate(),
    }));
    const columns: ColumnsType<OpenApiCredential> = [
      { title: '凭据名称', dataIndex: 'name', width: 180 },
      { title: 'Key ID', dataIndex: 'keyId', width: 260 },
      {
        title: '状态',
        dataIndex: 'enabled',
        width: 90,
        render: (enabled: boolean) => (
          <Tag color={enabled ? 'success' : 'default'}>{enabled ? '启用' : '停用'}</Tag>
        ),
      },
      {
        title: '过期时间',
        dataIndex: 'expiresAt',
        width: 180,
        render: (value) => value ?? '长期有效',
      },
      { title: '最近使用', dataIndex: 'lastUsedAt', render: (value) => value ?? '—' },
    ];
    return (
      <>
        <EditableDetailTable<OpenApiCredential>
          editable={editable}
          rowKey="id"
          columns={columns}
          dataSource={application?.credentials ?? []}
          selectedRowKeys={selectedKeys}
          onSelectedRowKeysChange={(keys) => {
            setSelectedKeys(keys);
            onSelectionChange(
              keys.length === 1
                ? application?.credentials?.find((credential) => credential.id === keys[0])
                : undefined,
            );
          }}
        />
        <AppModal
          open={modalOpen}
          title="创建凭据"
          width={600}
          bodyMode="natural"
          closeDisabled={createCredential.isPending}
          onCancel={() => setModalOpen(false)}
          afterOpenChange={(visible) => {
            if (!visible) form.resetFields();
          }}
          footer={
            <>
              <Button disabled={createCredential.isPending} onClick={() => setModalOpen(false)}>
                取消
              </Button>
              <Button
                type="primary"
                loading={createCredential.isPending}
                onClick={() => form.submit()}
              >
                创建
              </Button>
            </>
          }
        >
          <Form
            form={form}
            layout="vertical"
            className="sm-edit-form"
            disabled={createCredential.isPending}
            onFinish={(values) => {
              if (application && editable && !createCredential.isPending) {
                createCredential.mutate({ ...values, applicationId: application.id });
              }
            }}
          >
            <EditFormFields fields={credentialFields} maxColumns={2} />
          </Form>
        </AppModal>
        <AppModal
          open={Boolean(secret)}
          title="一次性凭据"
          width={600}
          bodyMode="natural"
          onCancel={() => setSecret(undefined)}
          footer={
            <Button type="primary" onClick={() => setSecret(undefined)}>
              我已安全保存
            </Button>
          }
        >
          <Alert type="warning" showIcon title="关闭后无法再次查看，请立即安全保存。" />
          {secret && (
            <Form layout="vertical" className="sm-edit-form">
              <FormFieldGrid maxColumns={2}>
                {[
                  ['Key ID', secret.keyId],
                  ['签名密钥（Base64）', secret.signingSecret],
                  ...(secret.requestEncryptionKey
                    ? ([['请求加密密钥（Base64）', secret.requestEncryptionKey]] as const)
                    : []),
                  ...(secret.responseEncryptionKey
                    ? ([['响应加密密钥（Base64）', secret.responseEncryptionKey]] as const)
                    : []),
                ].map(([label, value]) => (
                  <FormFieldCell key={label} fullWidth>
                    <Form.Item label={label} className="sm-edit-field-content">
                      <Typography.Text
                        className="sm-edit-readonly sm-openapi-secret-value"
                        copyable={{ text: value, tooltips: ['复制', '复制成功'] }}
                      >
                        {value}
                      </Typography.Text>
                    </Form.Item>
                  </FormFieldCell>
                ))}
              </FormFieldGrid>
            </Form>
          )}
        </AppModal>
      </>
    );
  },
);

export default OpenApiCredentialSection;
