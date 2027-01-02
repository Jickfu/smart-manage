import Reallocation from './Reallocation';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Table } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { billPushApi } from './api';
import { billPushKeys } from './queryKeys';
import type { BillIdentity, BillRelation } from './types';
import { useOpenBill } from './useOpenBill';

function RelationRows({ rows }: Pick<BillRelation, 'rows'>) {
  const quantities = rows.some((row) => row.originalQuantity != null);
  return (
    <Table
      size="small"
      rowKey={(row) =>
        [row.sourceEntryName, row.sourceRowId, row.targetEntryName, row.targetRowId].join(':')
      }
      pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
      dataSource={rows}
      scroll={quantities ? { x: 1040 } : undefined}
      columns={[
        { title: '源分录', dataIndex: 'sourceEntryName', ellipsis: true },
        { title: '源行标识', dataIndex: 'sourceRowId', width: 186, ellipsis: true },
        { title: '目标分录', dataIndex: 'targetEntryName', ellipsis: true },
        { title: '目标行标识', dataIndex: 'targetRowId', width: 186, ellipsis: true },
        {
          title: '初始下推量',
          dataIndex: 'originalQuantity',
          width: 148,
          ellipsis: true,
          align: 'right',
          hidden: !quantities,
          render: (amount?: string) => amount ?? '—',
        },
        {
          title: '最后保存量',
          dataIndex: 'quantity',
          width: 148,
          ellipsis: true,
          align: 'right',
          hidden: !quantities,
          render: (amount?: string) => amount ?? '—',
        },
        {
          title: '状态',
          dataIndex: 'deleted',
          ellipsis: true,
          width: 80,
          render: (deleted: boolean, row) =>
            deleted ? (row.originalQuantity != null ? '已释放' : '已删除') : '有效',
        },
      ]}
    />
  );
}

export default function RelationsDialog({
  bill: original,
  number: originalNumber,
  version,
  onClose,
}: {
  bill: BillIdentity;
  version?: number;
  number: string;
  onClose: () => void;
}) {
  const [path, setPath] = useState<BillRelation[]>([]);
  const last = path.at(-1);
  const bill = last
    ? { id: last.id, objectKey: last.objectKey, expectedOrgId: original.expectedOrgId }
    : original;
  const number = last?.number ?? originalNumber;
  const openBill = useOpenBill();
  const [opening, setOpening] = useState<BillRelation>();
  const query = useQuery({
    queryKey: billPushKeys.relations(bill),
    queryFn: ({ signal }) => billPushApi.relations(bill, signal),
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);
  const open = async (row: BillRelation) => {
    if (row.deleted || opening) return;
    setOpening(row);
    if (await openBill(row)) onClose();
    else setOpening(undefined);
  };
  return (
    <AppModal
      open
      title={'上下游单据 · ' + number}
      width={960}
      onCancel={onClose}
      closeDisabled={!!opening}
      footer={
        <>
          {' '}
          {last && (
            <Button disabled={!!opening} onClick={() => setPath(path.slice(0, -1))}>
              返回上级
            </Button>
          )}
          <Button disabled={!!opening} onClick={onClose}>
            关闭
          </Button>
        </>
      }
    >
      {error ? (
        <RequestErrorState error={error} onRetry={() => void query.refetch()} />
      ) : (
        <>
          {!last && version != null && query.data && (
            <Reallocation bill={bill} version={version} relations={query.data} onDone={onClose} />
          )}
          <Table<BillRelation>
            size="small"
            rowKey={(row) => row.relationId ?? [row.direction, row.objectKey, row.id].join(':')}
            dataSource={query.data}
            pagination={{ pageSize: 10, hideOnSinglePage: true, showSizeChanger: false }}
            loading={query.isPending || query.isFetching}
            locale={{ emptyText: '暂无可查看的上下游单据' }}
            scroll={{ x: 860 }}
            expandable={{
              rowExpandable: (row) => row.rows.length > 0,
              expandedRowRender: (row) => <RelationRows rows={row.rows} />,
            }}
            columns={[
              {
                title: '方向',
                dataIndex: 'direction',
                ellipsis: true,
                width: 72,
                render: (value: BillRelation['direction']) =>
                  value === 'UPSTREAM' ? '上游' : '下游',
              },
              { title: '单据类型', dataIndex: 'name', ellipsis: true },
              {
                title: '单据编号',
                dataIndex: 'number',
                width: 215,
                ellipsis: true,
                render: (value: string, row) =>
                  row.deleted ? (
                    value + '（已删除）'
                  ) : (
                    <Button
                      size="small"
                      type="link"
                      loading={opening === row}
                      disabled={!!opening && opening !== row}
                      onClick={() => void open(row)}
                    >
                      {value}
                    </Button>
                  ),
              },
              { title: '转换规则', dataIndex: 'ruleName', ellipsis: true },
              {
                title: '版本',
                dataIndex: 'publishedVersion',
                ellipsis: true,
                width: 70,
                render: (value: number) => 'V' + value,
              },
              { title: '下推时间', dataIndex: 'createdAt', width: 176, ellipsis: true },
              {
                title: '操作',
                width: 90,
                render: (_, row) => (
                  <Button
                    type="link"
                    size="small"
                    disabled={
                      row.deleted ||
                      !!opening ||
                      path.length >= 8 ||
                      (original.id === row.id && original.objectKey === row.objectKey) ||
                      path.some((step) => step.id === row.id && step.objectKey === row.objectKey)
                    }
                    onClick={() => setPath([...path, row])}
                  >
                    联查
                  </Button>
                ),
              },
            ]}
          />
        </>
      )}
    </AppModal>
  );
}
