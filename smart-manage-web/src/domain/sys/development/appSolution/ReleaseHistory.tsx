import DownloadOutlined from '@ant-design/icons/DownloadOutlined';
import { useState } from 'react';
import { Alert, Form, Input, Button } from 'antd';
import { DirectorySelection } from './DirectoryDetails';
import AppModal from '@/domain/common/component/AppModal';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { FormFieldGrid, FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import { appSolutionApi } from './api';
import type { Detail, Publish, Release } from './types';

export function ReleaseHistory({ detail, canDownload }: { detail?: Detail; canDownload: boolean }) {
  const download = useCommandMutation({
    mutationFn: async ({
      id,
      number,
      release,
    }: Pick<Detail, 'id' | 'number'> & Pick<Release, 'release'>) => {
      const archive = await appSolutionApi.download({ id, release });
      downloadBlob(archive, number + '-' + release + '.zip');
    },
  });
  return (
    <EditableDetailTable<Release>
      editable={false}
      rowKey="release"
      dataSource={detail?.releases ?? []}
      columns={[
        {
          title: '方案版本',
          dataIndex: 'release',
          width: 160,
          render: (release: string) =>
            canDownload ? (
              <Button
                type="link"
                size="small"
                icon={<DownloadOutlined />}
                title={'下载 ' + release + ' 方案包'}
                loading={download.isPending && download.variables?.release === release}
                disabled={download.isPending}
                onClick={() => {
                  if (detail) download.mutate({ id: detail.id, number: detail.number, release });
                }}
              >
                {release}
              </Button>
            ) : (
              release
            ),
        },
        { title: '发布时间', dataIndex: 'createTime', width: 190 },
        { title: '发布说明', dataIndex: 'description', render: (value?: string) => value || '—' },
        { title: '内容摘要', dataIndex: 'digest', width: 205, ellipsis: true },
      ]}
    />
  );
}

export function PublishModal({
  detail,
  versions,
  typed,
  directory,
  busy,
  onClose,
  onPublish,
}: {
  detail: Detail;
  versions: Publish['versions'];
  typed: Publish['versions'];
  directory: Detail['directory'];
  busy: boolean;
  onClose: () => void;
  onPublish: (args: Publish) => void;
}) {
  const [form] = Form.useForm<Pick<Publish, 'release' | 'description'>>();
  const [include, setInclude] = useState(!!directory?.owned);
  // 目录可展开时预留核对区，勾选前后保持标题和页脚位置不变。
  const hasDirectoryTable = !!directory && !directory.issue;
  const missing = directory?.homeReports?.filter((key) => !detail.reports.includes(key)) ?? [];
  const blocked = include && (!directory?.digest || !!missing.length);
  return (
    <AppModal
      open
      title={'发布方案 · ' + detail.name}
      width={hasDirectoryTable ? 840 : 600}
      bodyMode={hasDirectoryTable ? 'fixed' : 'scroll'}
      onCancel={onClose}
      closeDisabled={busy}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            取消
          </Button>
          <Button type="primary" loading={busy} disabled={blocked} onClick={() => form.submit()}>
            确认发布
          </Button>
        </>
      }
    >
      <Form
        form={form}
        disabled={busy}
        layout="vertical"
        variant="underlined"
        className="sm-edit-form sm-app-modal-content"
        onFinish={(values) =>
          !blocked &&
          onPublish({
            id: detail.id,
            version: detail.version,
            versions: include ? typed : versions,
            ...(include && directory?.digest ? { directoryDigest: directory.digest } : {}),
            release: values.release,
            description: values.description?.trim(),
          })
        }
      >
        {!!detail.flows?.length && (
          <Alert
            showIcon
            type="info"
            title="目标环境须先映射并核准以下流程，再确认安装或升级"
            description={detail.flows.map(({ key, version }) => (
              <div key={key}>
                {key} · V{version}
              </div>
            ))}
          />
        )}
        <FormFieldGrid maxColumns={2}>
          <FormFieldCell fullWidth>
            <Form.Item
              label="方案版本"
              name="release"
              className="sm-edit-field-content"
              tooltip={
                detail.latest
                  ? '当前版本 ' + detail.latest + '，请选择更高版本'
                  : '例如 1.0.0，发布后此版本内容不可更改'
              }
              rules={[
                { required: true, message: '请填写方案版本' },
                {
                  pattern: /^(?:0|[1-9]\d{0,7})(?:\.(?:0|[1-9]\d{0,7})){2}$/,
                  message: '请使用三段数字，每段不超过 8 位且不含多余前导零',
                },
              ]}
            >
              <Input
                maxLength={26}
                placeholder={
                  detail.latest ? '请输入高于 ' + detail.latest + ' 的版本' : '例如 1.0.0'
                }
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell fullWidth>
            <Form.Item name="description" label="发布说明" className="sm-edit-field-content">
              <Input.TextArea rows={3} maxLength={500} showCount />
            </Form.Item>
          </FormFieldCell>
        </FormFieldGrid>
        {directory && (
          <DirectorySelection
            directory={directory}
            members={[...detail.bills, ...detail.reports]}
            missing={missing}
            include={include}
            onChange={setInclude}
            disabled={busy}
          />
        )}
      </Form>
    </AppModal>
  );
}
