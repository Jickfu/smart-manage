import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Flex, Input, Select, Spin, Table, Typography } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { billQueryKeys } from '../billRuntime/queryKeys';
import { reportRoot } from '../report/queryKeys';
import { billDesignApi } from './api';
import { billDesignKeys } from './queryKeys';
import type { AccessField } from './types';
import './fieldAccess.css';

interface FieldAccessProps {
  objectKey: string;
  name: string;
  canSave: boolean;
  close: () => void;
}

/** 授权属于目标环境，必须按打开时的发布版本和授权版本整批保存，不写入设计稿。 */
export default function FieldAccessDialog({ objectKey, name, canSave, close }: FieldAccessProps) {
  const query = useQuery({
    queryKey: billDesignKeys.fieldAccess(objectKey),
    queryFn: ({ signal }) => billDesignApi.fieldAccess(objectKey, signal),
    gcTime: 0,
    meta: { errorPresentation: 'local' },
  });
  const snapshot = useEditSnapshot(query.data);
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const [keyword, setKeyword] = useState('');
  const [changes, setChanges] = useState<Map<string, AccessField>>(new Map());
  const save = useCommandMutation({
    mutationFn: billDesignApi.saveFieldAccess,
    successMessage: '字段权限已保存',
    onSuccess: async () => {
      close();
      // 统计卡片和明细也可能引用本次撤权的单头字段。
      await Promise.all([
        client.invalidateQueries({ queryKey: billQueryKeys.all }, { throwOnError: true }),
        client.resetQueries({ queryKey: reportRoot }, { throwOnError: true }),
      ]);
    },
  });
  const data = snapshot.data;
  const rows = data?.fields.map((field) => changes.get(field.fieldId) ?? field) ?? [];
  const managed = rows.filter((field) => field.managed);
  const roles = data?.roles.map((role) => ({
    value: role.id,
    label: role.name + ' · ' + role.number,
  }));
  const editable = !save.isPending && canSave && !query.error;
  const cancel = () => {
    if (!changes.size) return close();
    void confirm({
      type: 'warning',
      title: '放弃修改',
      description: '放弃“' + name + '”尚未保存的字段权限修改？',
      confirmText: '放弃',
      onConfirm: close,
    });
  };
  function change(row: AccessField, patch: Partial<AccessField>) {
    snapshot.capture();
    setChanges((current) => new Map(current).set(row.fieldId, { ...row, ...patch }));
  }
  function submit() {
    if (!data || !editable) return;
    const fields = managed.map(({ fieldId, readers, writers }) => ({ fieldId, readers, writers }));
    const restricted = fields.filter(
      (field) => !field.readers.length && !field.writers.length,
    ).length;
    const released = data.fields.filter(
      (row) => row.managed && changes.get(row.fieldId)?.managed === false,
    ).length;
    void confirm({
      type: 'warning',
      title: '保存字段权限',
      description:
        '“' +
        name +
        '”将对 ' +
        fields.length +
        ' 个字段按角色授权，其中 ' +
        restricted +
        ' 个仅内置管理员可访问。' +
        (released ? '另有 ' + released + ' 个字段将解除角色限制。' : ''),
      confirmText: '保存',
      onConfirm: () =>
        save.mutateAsync({
          objectKey,
          publishedVersion: data.publishedVersion,
          version: data.version,
          fields,
        }),
    });
  }
  function rolePicker(row: AccessField, kind: 'readers' | 'writers') {
    const other = kind === 'readers' ? 'writers' : 'readers';
    const label = kind === 'readers' ? '只读角色' : '可写角色';
    if (!row.managed) return null;
    return (
      <Select<string[]>
        mode="multiple"
        variant="borderless"
        className="sm-edit-control-full"
        allowClear
        maxTagCount="responsive"
        aria-label={row.name + label}
        placeholder={'选择' + label}
        showSearch={{ optionFilterProp: 'label' }}
        disabled={!editable}
        value={row[kind]}
        options={roles}
        onChange={(ids) =>
          change(row, { [kind]: ids, [other]: row[other].filter((id) => !ids.includes(id)) })
        }
      />
    );
  }
  const columns: ColumnsType<AccessField> = [
    { title: '实体', dataIndex: 'entityName', ellipsis: true, width: 120 },
    { title: '编码', dataIndex: 'key', ellipsis: true, width: 152 },
    { title: '名称', dataIndex: 'name', ellipsis: true, width: 140 },
    {
      title: '按角色授权',
      width: 102,
      align: 'center',
      render: (_value, row) => (
        <Checkbox
          aria-label={row.name + '按角色授权'}
          checked={row.managed}
          disabled={!editable}
          onChange={(event) => change(row, { managed: event.target.checked })}
        />
      ),
    },
    { title: '只读角色', width: 246, render: (_value, row) => rolePicker(row, 'readers') },
    { title: '可写角色', width: 246, render: (_value, row) => rolePicker(row, 'writers') },
  ];
  const text = keyword.trim().toLowerCase();
  return (
    <AppModal
      title={'字段权限 · ' + name}
      open
      width={1080}
      closeDisabled={save.isPending}
      onCancel={cancel}
      footer={
        <>
          <Button onClick={cancel} disabled={save.isPending}>
            {canSave ? '取消' : '关闭'}
          </Button>
          {canSave && (
            <Button
              type="primary"
              onClick={submit}
              loading={save.isPending}
              disabled={!changes.size || !!query.error}
            >
              保存
            </Button>
          )}
        </>
      }
    >
      <Flex vertical gap={12} className="sm-app-modal-content">
        {query.error && (
          <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
        )}
        {!query.error && !data && <Spin />}
        {!query.error && data && (
          <>
            <Flex align="center" justify="space-between" gap={12}>
              <Typography.Text type="secondary">
                勾选后仅授权角色可访问，可写包含可读。未选择角色时仅内置管理员可访问。
              </Typography.Text>
              <Input
                allowClear
                aria-label="查找字段"
                placeholder="实体、编码或名称"
                className="sm-bd-field-search"
                value={keyword}
                onChange={(event) => setKeyword(event.target.value)}
              />
            </Flex>
            <Table
              size="small"
              rowKey="fieldId"
              columns={columns}
              dataSource={rows.filter((row) =>
                [row.entityName, row.name, row.key].some((value) =>
                  value.toLowerCase().includes(text),
                ),
              )}
              pagination={false}
              scroll={{ x: 1006, y: '40vh' }}
            />
          </>
        )}
      </Flex>
    </AppModal>
  );
}
