import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, Flex, InputNumber, Select, Table } from 'antd';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { billRefreshKeys } from './useBillPush';
import { billPushApi } from './api';
import type { BillIdentity, BillRelation } from './types';

interface Props {
  bill: BillIdentity;
  version: number;
  relations: BillRelation[];
  onDone: () => void;
}

export default function Reallocation({ bill, version, relations, onDone }: Props) {
  const client = useQueryClient();
  const [rowId, setRowId] = useState<string>();
  const [amounts, setAmounts] = useState<Record<string, string>>({});
  const upstream = relations.filter((item) => item.direction === 'UPSTREAM' && !item.deleted);
  const lines = upstream.flatMap(({ relationId, number, rows }) =>
    rows
      .filter((line) => !line.deleted && line.quantity != null)
      .map((line) => ({ ...line, number, relationId })),
  );
  const groups = new Map<string, typeof lines>();
  for (const line of lines) {
    const existing = groups.get(line.targetRowId);
    if (existing) existing.push(line);
    else groups.set(line.targetRowId, [line]);
  }
  const merged = [...groups.entries()].filter(([, rows]) => rows.length > 1);
  const rows = merged.find(([id]) => id === rowId)?.[1] ?? [];
  const mutation = useCommandMutation({
    mutationFn: billPushApi.reallocate,
    successMessage: '来源分配已调整',
    onSuccess: async () => {
      onDone();
      await refreshEditQueries(client, [
        ...billRefreshKeys(bill),
        ...upstream.flatMap((item) =>
          billRefreshKeys({
            objectKey: item.objectKey,
            id: item.id,
            expectedOrgId: bill.expectedOrgId,
          }),
        ),
      ]);
    },
  });
  if (!merged.length) return null;
  const shares = rows.map((line) => ({
    relationId: line.relationId,
    quantity: amounts[line.relationId] ?? line.quantity ?? '',
  }));
  return (
    <Flex vertical gap="small">
      <Flex gap="small" align="center">
        <Select
          allowClear
          placeholder="选择合并行以调整来源数量"
          className="sm-edit-control-full"
          disabled={mutation.isPending}
          value={rowId}
          options={merged.map(([id, items]) => ({
            label: items[0]?.targetEntryName + ' · ' + id + '（' + items.length + ' 笔分配）',
            value: id,
          }))}
          onChange={(id) => {
            setAmounts({});
            setRowId(id);
          }}
        />
        {rowId && (
          <Button
            type="primary"
            loading={mutation.isPending}
            disabled={
              !rows.length || shares.some((item) => !item.quantity) || !Object.keys(amounts).length
            }
            onClick={() => mutation.mutate({ ...bill, version, rowId, shares })}
          >
            保存分配
          </Button>
        )}
      </Flex>
      {!!rows.length && (
        <Table
          size="small"
          rowKey="relationId"
          dataSource={rows}
          pagination={false}
          columns={[
            { title: '源单编码', dataIndex: 'number' },
            { title: '源行标识', dataIndex: 'sourceRowId' },
            { title: '当前占用', dataIndex: 'quantity' },
            {
              title: '调整后数量',
              render: (_, line, index) => (
                <InputNumber
                  stringMode
                  disabled={mutation.isPending}
                  controls={false}
                  value={shares[index]?.quantity}
                  onChange={(value) =>
                    setAmounts({ ...amounts, [line.relationId]: String(value ?? '') })
                  }
                />
              ),
            },
          ]}
        />
      )}
    </Flex>
  );
}
