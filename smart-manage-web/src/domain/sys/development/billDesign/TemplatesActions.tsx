import { useState } from 'react';
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query';
import { Button, Flex, Input, Segmented, Select, Space, Table, Tag, Typography } from 'antd';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import AppModal from '@/domain/common/component/AppModal';
import type { ObjectKind } from '../billRuntime/types';
import { billDesignAccess } from './permissions';
import { billDesignKeys } from './queryKeys';
import { coverages, templateApi, type BillTemplate } from './templateApi';
import {
  copyRow,
  copySource,
  systemTemplates,
  inCoverage,
  type LibraryMode,
  type LibraryRow,
} from './templateLibrary';
import TemplateSourceDialog from './TemplateSourceDialog';
import './billDesign.css';

interface TargetProps {
  application?: string;
  workspaceGroupId?: string;
  objectKind?: ObjectKind;
  onCreated: (objectKey: string) => void;
}

const permissions = billDesignAccess.permissions;
export default function TemplatesActions({
  disabled,
  ...target
}: TargetProps & { disabled?: boolean }) {
  const [open, setOpen] = useState(false);
  const access = usePermissionAccess(billDesignAccess.prefix);
  const administrator = useUserStore(selectIsAdministrator);
  if (!administrator || !access.can(permissions.templates) || !access.can(permissions.detail))
    return null;
  return (
    <>
      <Button type="primary" disabled={disabled} onClick={() => setOpen(true)}>
        模板库
      </Button>
      {open && (
        <TemplateLibrary
          {...target}
          onClose={() => setOpen(false)}
          onCreated={(key) => {
            setOpen(false);
            target.onCreated(key);
          }}
        />
      )}
    </>
  );
}

export function TemplateLibrary({
  onClose,
  objectKind,
  ...target
}: TargetProps & { onClose: () => void }) {
  const access = usePermissionAccess(billDesignAccess.prefix);
  const editable =
    access.can(permissions.save) && access.can(permissions.catalog) && access.can(permissions.list);
  const manage = access.can(permissions.manageTemplates);
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const [mode, setMode] = useState<LibraryMode>('templates');
  const [keyword, setKeyword] = useState('');
  const [selected, setSelected] = useState<{
    row: LibraryRow;
    preview: boolean;
    version?: number;
  }>();
  const [versions, setVersions] = useState(new Map<string, number>());
  const templates = useQuery({
    queryKey: billDesignKeys.templates(),
    queryFn: ({ signal }) => templateApi.list(signal),
    enabled: mode === 'templates',
    meta: { errorPresentation: 'local' },
  });
  const sources = useQuery({
    queryKey: billDesignKeys.copySources(),
    queryFn: ({ signal }) => templateApi.sources(signal),
    enabled: mode === 'copy',
    meta: { errorPresentation: 'local' },
  });
  const changeStatus = useMutation({
    mutationFn: templateApi.status,
    onSuccess: (_, command) => {
      feedback.success(command.enabled ? '模板已启用' : '模板已停用');
      void client.invalidateQueries({ queryKey: billDesignKeys.templates() });
    },
    onError: (error) => feedback.fromError(error, '调整模板状态失败'),
  });
  function toggle(item: BillTemplate) {
    const action = item.enabled ? '停用' : '启用';
    void confirm({
      type: 'warning',
      title: action + '业务模板“' + item.name + '”？',
      description: item.enabled
        ? '停用后将暂停新建和模板更新，已创建的设计不受影响。'
        : '启用后可在原有范围内创建和更新对象。',
      confirmText: action,
      onConfirm: () =>
        changeStatus.mutateAsync({
          number: item.number,
          version: item.version,
          enabled: !item.enabled,
        }),
    });
  }
  const query = { templates, system: undefined, copy: sources }[mode];
  let data: LibraryRow[] = systemTemplates;
  if (mode === 'templates') data = templates.data ?? [];
  if (mode === 'copy') data = (sources.data ?? []).map(copyRow);
  const filter = keyword.trim().toLowerCase();
  const rows = data.filter(
    (row) =>
      (!objectKind || row.objectKind === objectKind) &&
      [row.name, row.number].some((text) => text.toLowerCase().includes(filter)),
  );
  const business = mode === 'templates';
  function open(row: LibraryRow, preview: boolean) {
    setSelected({ row, preview, version: business ? versions.get(row.number) : undefined });
  }
  return (
    <>
      <AppModal
        open
        width={business ? 1080 : 860}
        title="模板库"
        onCancel={onClose}
        footer={<Button onClick={onClose}>关闭</Button>}
      >
        <Flex vertical gap={12} className="sm-bd-dialog-content">
          <Flex justify="space-between" gap={12} wrap>
            <Segmented<LibraryMode>
              value={mode}
              onChange={(value) => {
                setMode(value);
                setKeyword('');
              }}
              options={[
                { label: '业务模板', value: 'templates' },
                { label: '系统模板', value: 'system' },
                { label: '复制已有对象', value: 'copy' },
              ]}
            />
            <Input
              aria-label="搜索模板或对象"
              allowClear
              placeholder="搜索名称或编码"
              className="sm-bd-template-search"
              value={keyword}
              onChange={(event) => setKeyword(event.target.value)}
            />
          </Flex>
          {query?.error ? (
            <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<LibraryRow>
              key={mode}
              rowKey="number"
              size="small"
              dataSource={rows}
              loading={query?.isPending}
              pagination={{ pageSize: 8, showSizeChanger: false, hideOnSinglePage: true }}
              locale={{
                emptyText:
                  business && !filter
                    ? '暂无业务模板，可使用系统模板或从已发布对象复制'
                    : '暂无匹配项',
              }}
              columns={[
                { title: '名称', dataIndex: 'name', ellipsis: true },
                { title: '编码', dataIndex: 'number', ellipsis: true },
                {
                  title: '类型',
                  width: 86,
                  render: (_, row) => (row.objectKind === 'MASTER_DATA' ? '基础资料' : '单据'),
                },
                ...(mode === 'system'
                  ? [{ title: '说明', dataIndex: 'description', width: 280 }]
                  : [
                      {
                        title: '版本',
                        width: business ? 110 : 72,
                        render: (_: unknown, row: LibraryRow) =>
                          'revision' in row && row.revision > 1 ? (
                            <Select
                              aria-label={row.name + '模板版本'}
                              size="small"
                              value={versions.get(row.number) ?? row.revision}
                              options={Array.from({ length: row.revision }, (_, index) => ({
                                value: row.revision - index,
                                label: 'V' + (row.revision - index),
                              }))}
                              onChange={(value) =>
                                setVersions(new Map(versions).set(row.number, value))
                              }
                            />
                          ) : (
                            'V' + copySource(row)?.revision
                          ),
                      },
                    ]),
                ...(business
                  ? [
                      {
                        title: '可用范围',
                        width: 98,
                        render: (_: unknown, row: LibraryRow) =>
                          'coverage' in row && coverages[row.coverage],
                      },
                      {
                        title: '状态',
                        width: 78,
                        render: (_: unknown, row: LibraryRow) =>
                          'enabled' in row && (
                            <Tag color={row.enabled ? 'success' : undefined}>
                              {row.enabled ? '启用' : '停用'}
                            </Tag>
                          ),
                      },
                    ]
                  : []),
                {
                  title: '操作',
                  width: { templates: 202, copy: 142, system: 80 }[mode],
                  render: (_, row) => {
                    const allowed =
                      !('revision' in row) ||
                      (row.enabled && (!target.application || inCoverage(row, target.application)));
                    return (
                      <Space size={0}>
                        {editable && (
                          <Button
                            type="link"
                            size="small"
                            disabled={!allowed}
                            onClick={() => open(row, false)}
                          >
                            {mode === 'copy' ? '复制' : '使用'}
                          </Button>
                        )}
                        {'publishedVersion' in row && (
                          <Button type="link" size="small" onClick={() => open(row, true)}>
                            预览
                          </Button>
                        )}
                        {manage && 'revision' in row && (
                          <Button
                            type="link"
                            size="small"
                            disabled={changeStatus.isPending}
                            onClick={() => toggle(row)}
                          >
                            {row.enabled ? '停用' : '启用'}
                          </Button>
                        )}
                      </Space>
                    );
                  },
                },
              ]}
              expandable={
                business
                  ? {
                      expandedRowRender: (row) =>
                        'revision' in row && (
                          <Flex vertical gap={4}>
                            <Typography.Text>
                              来源对象　{row.sourceKey}　最近发布版 V{row.publishedVersion}
                            </Typography.Text>
                            <Typography.Text>
                              使用对象　{row.consumers.join('、') || '暂无'}
                            </Typography.Text>
                            {row.description && (
                              <Typography.Text>说明　{row.description}</Typography.Text>
                            )}
                          </Flex>
                        ),
                    }
                  : undefined
              }
            />
          )}
        </Flex>
      </AppModal>
      {selected && (selected.preview || editable) && (
        <TemplateSourceDialog
          {...target}
          row={selected.row}
          source={copySource(selected.row, selected.version)}
          preview={selected.preview}
          onClose={() => setSelected(undefined)}
        />
      )}
    </>
  );
}
