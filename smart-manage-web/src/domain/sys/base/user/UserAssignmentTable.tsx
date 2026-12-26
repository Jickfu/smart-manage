import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { forwardRef, useImperativeHandle, useRef, useState } from 'react';
import type { Key } from 'react';
import { Form, Input, Switch } from 'antd';
import type { FormListOperation } from 'antd/es/form';
import type { ColumnsType } from 'antd/es/table';
import RefSelector from '@/domain/common/component/RefSelector';
import { useQueryClient } from '@tanstack/react-query';
import { orgApi } from '../org/api';
import { orgQueryKeys } from '../org/queryKeys';
import { queryOrgOptions } from '../org/refSelector/queryOrgOptions';
import type { OrgOptionVO } from '../org/types';
import type { OrgRefRecord } from '@/domain/sys/base/org/refSelector/useOrgRefSelector';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';

interface UserAssignmentTableProps {
  editable: boolean;
  onSelectionChange?: (hasSelection: boolean) => void;
}

interface AssignmentRow {
  key: number;
  name: number;
}

export interface UserAssignmentTableRef {
  add: () => void;
  removeSelected: () => void;
}

function OrganizationLongName({ fieldName }: { fieldName: number }) {
  const form = Form.useFormInstance();
  const org = Form.useWatch(['assignments', fieldName, 'org'], form) as OrgRefRecord | undefined;
  const assignments = form.getFieldValue('assignments') as Array<{
    orgNamePath?: string;
    archived?: boolean;
    enabled?: boolean;
  }>;
  const item = assignments[fieldName];
  // 新选的组织自带完整路径，不能继续展示原任职的历史状态。
  const status = org?.namePath
    ? ''
    : item?.archived
      ? '（已封存）'
      : item?.enabled === false
        ? '（已停用）'
        : '';
  return org ? (org.namePath ?? item?.orgNamePath ?? '') + status : '';
}

export const UserAssignmentTable = forwardRef<UserAssignmentTableRef, UserAssignmentTableProps>(
  function UserAssignmentTable({ editable, onSelectionChange }, ref) {
    const feedback = useOperationFeedback();
    const form = Form.useFormInstance();
    const queryClient = useQueryClient();
    const operationsRef = useRef<FormListOperation | null>(null);
    const indexByKeyRef = useRef(new Map<Key, number>());
    const [selectedRowKeys, setSelectedRowKeys] = useState<Key[]>([]);

    useImperativeHandle(ref, () => ({
      add: () => {
        const assignments = form.getFieldValue('assignments') ?? [];
        operationsRef.current?.add({ isOrgLeader: false, isPrimary: assignments.length === 0 });
      },
      removeSelected: () => {
        const selectedIndexes = selectedRowKeys
          .map((key) => indexByKeyRef.current.get(key))
          .filter((index): index is number => index !== undefined);
        const assignments = form.getFieldValue('assignments') ?? [];
        const removesPrimary = selectedIndexes.some((index) => assignments[index]?.isPrimary);
        if (removesPrimary && selectedIndexes.length < assignments.length) {
          feedback.warning('请先将其他任职设为主职');
          return;
        }
        operationsRef.current?.remove(selectedIndexes);
        setSelectedRowKeys([]);
        onSelectionChange?.(false);
      },
    }));

    return (
      <Form.List name="assignments">
        {(fields, operations) => {
          operationsRef.current = operations;
          indexByKeyRef.current = new Map(fields.map((field) => [field.key, field.name]));
          const rows = fields.map((field) => ({ key: field.key, name: field.name }));
          const columns: ColumnsType<AssignmentRow> = [
            {
              title: <RequiredDetailColumnTitle>部门</RequiredDetailColumnTitle>,
              width: 240,
              render: (_, row) => (
                <Form.Item
                  name={[row.name, 'org']}
                  rules={[{ required: true, message: '请选择部门' }]}
                >
                  <RefSelector<OrgOptionVO & Record<string, unknown>>
                    selectorKey={['user-assignment-org']}
                    fetchFn={async (params) =>
                      queryOrgOptions(
                        await queryClient.fetchQuery({
                          queryKey: orgQueryKeys.options(),
                          queryFn: orgApi.options,
                          staleTime: 30_000,
                          meta: { errorPresentation: 'local' },
                        }),
                        params,
                      )
                    }
                    fieldNames={{ key: 'id', label: 'name' }}
                    displayRender={(org) => org.name}
                    columns={[
                      { title: '编码', dataIndex: 'number', width: 160 },
                      { title: '名称', dataIndex: 'name', width: 180 },
                      { title: '长名称', dataIndex: 'namePath' },
                    ]}
                    modalTitle="选择部门"
                    placeholder="请选择部门"
                    disabled={!editable}
                  />
                </Form.Item>
              ),
            },
            {
              title: '部门长名称',
              render: (_, row) => <OrganizationLongName fieldName={row.name} />,
            },
            {
              title: <RequiredDetailColumnTitle>职位</RequiredDetailColumnTitle>,
              width: 180,
              render: (_, row) => (
                <Form.Item
                  name={[row.name, 'position']}
                  rules={[
                    { required: true, message: '职位不能为空' },
                    { max: 200, message: '职位不能超过200个字符' },
                  ]}
                >
                  <Input variant="borderless" disabled={!editable} />
                </Form.Item>
              ),
            },
            {
              title: '负责人',
              width: 90,
              align: 'center',
              render: (_, row) => (
                <Form.Item name={[row.name, 'isOrgLeader']} valuePropName="checked">
                  <Switch disabled={!editable} />
                </Form.Item>
              ),
            },
            {
              title: '主职',
              width: 80,
              align: 'center',
              render: (_, row) => (
                <Form.Item name={[row.name, 'isPrimary']} valuePropName="checked">
                  <Switch
                    disabled={!editable}
                    onChange={(checked) => {
                      if (!checked) {
                        form.setFieldValue(['assignments', row.name, 'isPrimary'], true);
                        feedback.warning('请直接将其他任职设为主职');
                        return;
                      }
                      const assignments = (form.getFieldValue('assignments') ?? []).map(
                        (assignment: Record<string, unknown>, index: number) => ({
                          ...assignment,
                          isPrimary: index === row.name,
                        }),
                      );
                      form.setFieldValue('assignments', assignments);
                    }}
                  />
                </Form.Item>
              ),
            },
          ];
          return (
            <div className="sm-user-assignment-editor">
              <EditableDetailTable
                editable={editable}
                rowKey="key"
                columns={columns}
                dataSource={rows}
                selectedRowKeys={selectedRowKeys}
                onSelectedRowKeysChange={(keys) => {
                  setSelectedRowKeys(keys);
                  onSelectionChange?.(keys.length > 0);
                }}
              />
            </div>
          );
        }}
      </Form.List>
    );
  },
);
