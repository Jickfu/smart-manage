import { useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Descriptions, Flex, Table, Tabs, Typography } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { generateUUID } from '@/utils';
import { usePublishedBill } from '../../billRuntime/usePublishedBill';
import type { BillRecord } from '../../billRuntime/types';
import { candidateValue } from '../candidateValue';
import { billPushApi } from './api';
import { billPushKeys } from './queryKeys';
import type { AllocationSource, BatchCommand, BatchResult, PushOption, PushSource } from './types';
import { billRefreshKeys } from './useBillPush';
import { useOpenBill } from './useOpenBill';
import { allocationPlan, type Allocation } from './batchAllocation';
import BatchAllocationTable from './BatchAllocationTable';

import {
  pushReceiptKey,
  readPushReceipt,
  storePushReceipt,
  clearPushReceipt,
  definitiveRejection,
} from './pushReceipt';

interface Props {
  userId: string;
  source: PushSource;
  records: AllocationSource[];
  option: PushOption;
  appendTo?: BillRecord;
  onBack: () => void;
  onClose: () => void;
  onPushed?: () => void;
}
export default function BatchDialog({
  userId,
  source,
  records,
  option,
  appendTo,
  onBack,
  onClose,
  onPushed,
}: Props) {
  const client = useQueryClient();
  const openBill = useOpenBill();
  const { ruleId, publishedVersion, distribution, targetKey } = option;
  const target = usePublishedBill(targetKey.replaceAll('.', '/'));
  const choices = useQuery({
    queryKey: billPushKeys.distribution(source, records, ruleId + ':' + publishedVersion),
    queryFn: async ({ signal }) => {
      const rows: Allocation[] = [];
      for (const record of records) {
        const options =
          record.id === source.id
            ? [option]
            : await billPushApi.options(
                { ...source, id: record.id, version: record.version },
                signal,
              );
        const detail = options.find(
          (candidate) =>
            candidate.ruleId === ruleId && candidate.publishedVersion === publishedVersion,
        )?.quantityEntries?.[0];
        if (!detail) throw new Error(record.number + ' 无可分配明细，请返回重新选单');
        for (const row of detail.rows)
          rows.push({
            key: record.id + ':' + row.id,
            source: record,
            row,
            amount: row.remaining,
            values: {},
            selected: false,
          });
      }
      return rows;
    },
    retry: false,
    gcTime: 0,
    staleTime: Infinity,
    meta: { errorPresentation: 'local-initial' },
  });
  const [changes, setChanges] = useState<Allocation[]>();
  const [check, setCheck] = useState<{ command: BatchCommand; result: BatchResult }>();
  const [done, setDone] = useState<BatchResult>();
  const [uncertain, setUncertain] = useState(false);
  const mutation = useCommandMutation({
    mutationFn: async (command: BatchCommand) => {
      if (!command.confirmation) return billPushApi.batch(command);
      // 存储中仅保留核对用的请求标识，不持久化供应商、分配值等业务数据。
      const sources = Array.from(
        new Map(command.parts.map((part) => [part.id, part])).values(),
      ).map((part) => {
        const bill = {
          id: part.id,
          objectKey: source.objectKey,
          expectedOrgId: source.expectedOrgId,
        };
        const key = pushReceiptKey(userId, bill);
        const pending = readPushReceipt(key, bill);
        if (pending && pending.requestId !== command.requestId)
          throw new Error('源单仍有待核对的请求，请先查看上下游');
        return { bill, key, version: part.version, pending };
      });
      const receipts = sources.map(({ bill, key, version }) =>
        storePushReceipt(key, {
          ...bill,
          version,
          businessDate: command.businessDate,
          ruleId,
          publishedVersion,
          requestId: command.requestId,
          quantities: [],
        }),
      );
      const clear = () =>
        sources.forEach(({ bill, key }, index) => clearPushReceipt(key, bill, receipts[index]!));
      try {
        const response = await billPushApi.batch(command);
        clear();
        return response;
      } catch (error) {
        if (!uncertain && definitiveRejection(error) && sources.every((item) => !item.pending))
          clear();
        else setUncertain(true);
        throw error;
      }
    },
    retry: false,
    gcTime: 0,
    networkMode: 'always',
    onSuccess: async (result, command) => {
      if (result.confirmation) {
        setCheck({ command: { ...command, confirmation: result.confirmation }, result });
        return;
      }
      setDone(result);
      const identities = [
        ...records.map((record) => ({ ...source, id: record.id })),
        ...result.receipts.map((receipt) => ({
          objectKey: receipt.objectKey,
          id: receipt.id,
          expectedOrgId: source.expectedOrgId,
        })),
      ];
      await refreshEditQueries(
        client,
        identities.flatMap((bill) =>
          billRefreshKeys({
            id: bill.id,
            objectKey: bill.objectKey,
            expectedOrgId: bill.expectedOrgId,
          }),
        ),
      );
    },
  });
  const active = mutation.isPending;
  const close = () => {
    if (active) return;
    onClose();
    if (done) onPushed?.();
  };
  const params = distribution?.parameters ?? [];
  const quantity = option.quantityEntries?.[0];
  const rows = changes ?? choices.data ?? [];
  const plan = quantity && allocationPlan(quantity, rows, params);
  const definition = target.data?.definition;
  const entry = definition?.entities.find((item) => item.id === quantity?.targetEntryId);
  const head = definition?.entities[0];
  const compatible =
    entry && head && distribution && target.data?.publishedVersion === distribution.targetVersion;
  const error = choices.error ?? target.error;
  const action = appendTo ? '追加' : '生成';
  const next = () => {
    if (check) {
      mutation.mutate(check.command);
      return;
    }
    if (!plan || plan.error || !plan.parts.length) return;
    mutation.mutate({
      objectKey: source.objectKey,
      expectedOrgId: source.expectedOrgId,
      businessDate: source.businessDate,
      requestId: generateUUID(),
      ruleId,
      publishedVersion,
      targetId: appendTo?.id,
      targetVersion: appendTo?.version,
      parts: plan.parts,
    });
  };
  const selected = rows.filter((row) => row.selected);
  return (
    <AppModal
      open
      width={done ? 680 : 1120}
      title={option.name + ' · ' + (done ? '生成结果' : check ? '核对分组' : '分配明细')}
      closeDisabled={active}
      onCancel={close}
      footer={
        done ? (
          <Button type="primary" onClick={close}>
            完成
          </Button>
        ) : (
          <>
            <Button disabled={active} onClick={close}>
              取消
            </Button>
            <Button
              disabled={active || uncertain}
              onClick={() => (check ? setCheck(undefined) : onBack())}
            >
              上一步
            </Button>
            <Button
              type="primary"
              loading={active}
              disabled={
                !(uncertain && check) &&
                (!compatible || !!error || !!plan?.error || !plan?.parts.length)
              }
              onClick={next}
            >
              {uncertain ? '按原请求重试' : check ? '确认' + action : '预览分组'}
            </Button>
          </>
        )
      }
    >
      <div className="sm-app-modal-content">
        {uncertain && !done && (
          <Alert
            type="warning"
            showIcon
            title="执行结果待核对，可按原请求重试。关闭后请到源单上下游核对，避免重复生成。"
          />
        )}
        {!!done?.unavailableCount && (
          <Alert
            type="warning"
            showIcon
            title={done.unavailableCount + ' 张原目标已删除或不可见，未重复生成。'}
          />
        )}
        {done ? (
          <Table
            rowKey="id"
            size="small"
            dataSource={done.receipts}
            pagination={{ pageSize: 8, hideOnSinglePage: true }}
            columns={[
              { title: '单据名称', dataIndex: 'name' },
              { title: '单据编码', dataIndex: 'number' },
              {
                title: '操作',
                width: 96,
                render: (_, receipt) => (
                  <Button type="link" onClick={() => void openBill(receipt)}>
                    查看单据
                  </Button>
                ),
              },
            ]}
          />
        ) : uncertain && check && (!compatible || error) ? (
          <Typography.Text>将按上次确认的分配核对原请求。</Typography.Text>
        ) : error ? (
          <RequestErrorState
            error={error}
            onRetry={() => Promise.all([choices.refetch(), target.refetch()])}
          />
        ) : !compatible || !target.data || !choices.data ? (
          <Alert
            type={target.isLoading || choices.isLoading ? 'info' : 'warning'}
            title={
              target.isLoading || choices.isLoading
                ? '正在读取可用明细'
                : '目标版本已变更，请返回刷新'
            }
          />
        ) : check ? (
          <Flex vertical gap="small">
            <Typography.Text>
              {action} {check.result.groups.length} 张{option.targetName}，共 {selected.length}{' '}
              笔分配。
              {appendTo
                ? '显示原单 ' + appendTo.number + ' 追加后的表头和本次变更行，数量为写入后总量。'
                : ''}
            </Typography.Text>
            <Tabs
              items={check.result.groups.map(({ preview, businessDate, allocations }, index) => ({
                key: String(index),
                label: option.targetName + ' ' + (index + 1),
                children: (
                  <Flex vertical gap="small">
                    <Descriptions
                      size="small"
                      items={[
                        { key: 'date', label: '业务日期', children: businessDate },
                        ...head.fields
                          .filter((field) => field.key in preview.head.values)
                          .map((field) => ({
                            key: field.id,
                            label: field.name,
                            children: candidateValue(field, preview.head),
                          })),
                      ]}
                    />
                    <Table
                      size="small"
                      rowKey="index"
                      scroll={{ x: 'max-content' }}
                      dataSource={preview.entries[entry.key]?.map((row, position) => ({
                        ...row,
                        index: position,
                      }))}
                      pagination={{ pageSize: 8, hideOnSinglePage: true }}
                      columns={[
                        {
                          title: '来源分配',
                          width: 240,
                          render: (_, item) =>
                            allocations[item.index]
                              ?.map((ordinal) => {
                                const allocation = selected[ordinal - 1];
                                return allocation
                                  ? allocation.source.number +
                                      ' 第' +
                                      allocation.row.position +
                                      '行 × ' +
                                      allocation.amount
                                  : '';
                              })
                              .join('、'),
                        },
                        ...entry.fields
                          .filter((field) => field.access !== 'HIDDEN')
                          .map((field) => ({
                            title: field.name,
                            key: field.id,
                            width: 148,
                            ellipsis: true,
                            render: (_: unknown, item: typeof preview.head) =>
                              candidateValue(field, item),
                          })),
                      ]}
                    />
                  </Flex>
                ),
              }))}
            />
          </Flex>
        ) : (
          <Flex vertical gap="small">
            <Typography.Text type={plan?.error ? 'danger' : 'secondary'}>
              {plan?.error ??
                '已选 ' +
                  selected.length +
                  ' 笔。填充会同步全部勾选行的参数，包括其他页或已被筛选隐藏的行。'}
            </Typography.Text>
            <BatchAllocationTable
              target={target.data}
              entry={entry}
              rows={rows}
              onChange={(value) => {
                if (!active) setChanges(value);
              }}
              distribution={distribution}
              appendTo={appendTo}
            />
          </Flex>
        )}
      </div>
    </AppModal>
  );
}
