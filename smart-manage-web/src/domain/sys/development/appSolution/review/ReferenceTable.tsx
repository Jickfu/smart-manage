import { useState } from 'react';
import { Button, Checkbox, Flex, Pagination, Table, Typography } from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import { useRoleRefSelector } from '@/domain/sys/base/role/refSelector/useRoleRefSelector';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useReviewEditor } from './reviewContext';
import type { Mapping, Reference } from './types';

function identity(reference: Pick<Mapping, 'kind' | 'number'>) {
  return reference.kind + ':' + reference.number;
}

const none: string[] = [];
const pageSize = 20;
export function ReferenceTable() {
  const { review, settings, disabled, change } = useReviewEditor();
  const [requestedPage, setPage] = useState(1);
  const [pendingOnly, setPendingOnly] = useState(false);
  const [names, setNames] = useState<Record<string, string>>({});
  const users = useUserRefSelector({ title: '选择目标人员' });
  const roles = useRoleRefSelector({ excludedIds: none });
  const selected = new Map(
    settings.mappings.map((mapping) => [identity(mapping), mapping.targetId]),
  );
  const verified = new Map(
    review.settings.mappings.map((mapping) => [identity(mapping), mapping.targetId]),
  );
  // 同一编码在审批节点、办理节点和人员变量中可能重复出现，整份方案只提交一个目标。
  function assign(reference: Reference, id?: string, name?: string | null) {
    const mappings = settings.mappings.filter((item) => identity(item) !== identity(reference));
    if (id) {
      mappings.push({ kind: reference.kind, number: reference.number, targetId: id });
      setNames((previous) => ({ ...previous, [identity(reference)]: name || id }));
    }
    change({ mappings });
  }
  function unresolved(reference: Reference) {
    const id = selected.get(identity(reference));
    return !id || (id === verified.get(identity(reference)) && !reference.targetName);
  }
  const pending = review.references.filter(unresolved);
  const rows = pendingOnly ? pending : review.references;
  const page = Math.min(requestedPage, Math.max(1, Math.ceil(rows.length / pageSize)));
  return (
    <Flex vertical gap="small">
      <Flex justify="space-between" align="center">
        <Typography.Text type="secondary">
          同编码仅作建议。选择目标后，所有列出的位置使用同一映射。
        </Typography.Text>
        <Flex align="center" gap="small">
          <Checkbox
            checked={pendingOnly}
            onChange={(event) => {
              setPage(1);
              setPendingOnly(event.target.checked);
            }}
          >
            仅看待处理（{pending.length}）
          </Checkbox>
          <Pagination
            size="small"
            hideOnSinglePage
            showSizeChanger={false}
            current={page}
            total={rows.length}
            pageSize={pageSize}
            onChange={setPage}
          />
        </Flex>
      </Flex>
      <Table<Reference>
        size="small"
        tableLayout="fixed"
        pagination={false}
        rowKey={identity}
        locale={{ emptyText: '没有待处理的映射' }}
        dataSource={rows.slice((page - 1) * pageSize, page * pageSize)}
        columns={[
          {
            title: '类型',
            width: 70,
            render: (_value, row) => (row.kind === 'ROLE' ? '角色' : '人员'),
          },
          { title: '来源编码', width: 149, dataIndex: 'number' },
          {
            title: '引用位置',
            render: (_value, row) =>
              row.locations.map((location, index) => <div key={index}>{location}</div>),
          },
          {
            title: '同编码候选',
            width: 200,
            render: (_value, row) =>
              row.suggestedId ? (
                <>
                  {row.suggestedName ?? row.suggestedId}
                  {!disabled && row.suggestedId !== selected.get(identity(row)) && (
                    <Button
                      type="link"
                      size="small"
                      onClick={() => assign(row, row.suggestedId ?? undefined, row.suggestedName)}
                    >
                      采用
                    </Button>
                  )}
                </>
              ) : (
                '未找到'
              ),
          },
          {
            title: '映射到本环境',
            width: 224,
            render: (_value, row) => {
              const key = identity(row);
              const id = selected.get(key);
              const name = id && (id === verified.get(key) ? row.targetName : names[key]);
              return (
                <RefSelector
                  {...(row.kind === 'ROLE' ? roles : users)}
                  mode={row.kind === 'ROLE' ? 'default' : 'tree-table'}
                  disabled={disabled}
                  modalTitle={row.kind === 'ROLE' ? '选择目标角色' : '选择目标人员'}
                  placeholder={row.kind === 'ROLE' ? '请选择角色' : '请选择人员'}
                  displayRender={(record) => String(record.name)}
                  value={id ? { id, name: name || '已失效（' + id + '）' } : null}
                  onChange={(record) => {
                    if (!Array.isArray(record))
                      assign(
                        row,
                        record ? String(record.id) : undefined,
                        record ? String(record.name) : undefined,
                      );
                  }}
                />
              );
            },
          },
        ]}
      />
    </Flex>
  );
}
