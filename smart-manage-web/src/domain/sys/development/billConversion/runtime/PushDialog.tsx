import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Flex, Form, Table } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { generateUUID } from '@/utils';
import { billPushApi } from './api';
import { billPushKeys } from './queryKeys';
import { selectedQuantities, type Quantities } from './pushQuantity';
import QuantitySelection from './QuantitySelection';
import BatchDialog from './BatchDialog';
import type { BillRecord } from '../../billRuntime/types';
import type { AllocationSource, BillIdentity, DrawRule, PushOption } from './types';
import { useBillPush } from './useBillPush';

interface Props {
  bill: BillIdentity;
  userId: string;
  version: number;
  number: string;
  onClose: () => void;
  onPushed?: () => void;
  draw?: DrawRule;
  onBack?: () => void;
  records?: AllocationSource[];
  appendTo?: BillRecord;
}

function optionKey(option: Pick<PushOption, 'ruleId' | 'publishedVersion'>) {
  return option.ruleId + ':' + option.publishedVersion;
}

export default function PushDialog({
  bill,
  userId,
  number,
  version,
  onClose,
  onPushed,
  draw,
  onBack,
  records,
  appendTo,
}: Props) {
  const { pending, running, execute, discard } = useBillPush(bill, userId, () => {
    onClose();
    onPushed?.();
  });
  const [batch, setBatch] = useState<PushOption>();
  const retry = pending?.command;
  const [date, setDate] = useState(beijingNow);
  const [choice, setChoice] = useState<string>();
  const source = { ...bill, version, businessDate: date.format(DATE_FORMAT) };
  const query = useQuery({
    queryKey: billPushKeys.options(source),
    queryFn: ({ signal }) => billPushApi.options(source, signal),
    enabled: !pending,
    refetchOnMount: 'always',
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);
  // 选单按不可变的规则版本核对。切换业务日期后不能自动改用其他规则或目标。
  const options = (query.data ?? []).filter(
    (option) =>
      (!records || records.length < 2 || option.distribution) &&
      (!appendTo || option.distribution?.append) &&
      (!draw || (option.targetKey === draw.targetKey && optionKey(option) === optionKey(draw))),
  );
  const selected =
    options.length === 1 ? options[0] : options.find((option) => optionKey(option) === choice);
  const ready = !error && !query.isFetching && query.isSuccess && !running;
  const [selection, setSelection] = useState<{ option: PushOption; value: Quantities }>();
  // 日期、规则或服务端行快照已变时不能沿用旧的行选择及可用额度。
  if (selection && selection.option !== selected) setSelection(undefined);
  const quantities: Quantities =
    selection && selection.option === selected ? selection.value : new Map();
  const entries = selected?.quantityEntries ?? [];
  const counted = !selected?.distribution && entries.length > 0;
  if (batch && !pending)
    return (
      <BatchDialog
        userId={userId}
        source={source}
        records={records ?? [{ id: bill.id, version, number }]}
        option={batch}
        onBack={() => setBatch(undefined)}
        onClose={onClose}
        onPushed={onPushed}
        appendTo={appendTo}
      />
    );
  const { rows, error: quantityError } = selectedQuantities(counted ? entries : [], quantities);
  const canPush = ready && !!selected && (!counted || (!quantityError && rows.length > 0));
  if (pending && draw && optionKey(pending) !== optionKey(draw)) {
    return (
      <AppModal
        open
        title={'选单生成 · ' + number}
        width={580}
        onCancel={onClose}
        footer={
          <>
            <Button onClick={onClose}>关闭</Button>
            <Button type="primary" onClick={onBack}>
              返回重选
            </Button>
          </>
        }
      >
        <div className="sm-app-modal-content">
          <Alert
            type="warning"
            showIcon
            title="源单有其他规则或版本的下推结果待核对"
            description="请回到源单的下推窗口核对上次请求，确认后再选单生成。"
          />
        </div>
      </AppModal>
    );
  }
  const push = () => {
    if (!canPush || !selected || pending) return;
    if (selected.distribution) {
      setBatch(selected);
      return;
    }
    const { ruleId, publishedVersion, name, targetName, allowRepeat, hasWriteback } = selected;
    void execute(
      {
        ...source,
        ruleId,
        publishedVersion,
        requestId: generateUUID(),
        ...(counted && { quantities: rows }),
      },
      '根据源单 ' +
        number +
        '，使用“' +
        name +
        '” V' +
        publishedVersion +
        ' 生成一张“' +
        targetName +
        '”草稿。\n业务日期：' +
        source.businessDate +
        (counted ? '\n本次按所填数量下推 ' + rows.length + ' 条源行。' : '') +
        (hasWriteback ? '\n将按规则累计反写源单，后续修改、删除目标单会相应调整。' : '') +
        (allowRepeat ? '\n此规则允许重复下推，请确认未重复发起。' : ''),
    );
  };
  return (
    <AppModal
      open
      title={(draw ? '选单生成 · ' : '下推 · ') + number}
      width={counted && !pending ? 1000 : 720}
      closeDisabled={running}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={running} onClick={onClose}>
            {pending ? '关闭' : '取消'}
          </Button>
          {onBack && (
            <Button disabled={running} onClick={onBack}>
              返回重选
            </Button>
          )}
          {pending && (
            <Button disabled={running} onClick={() => void discard()}>
              结束核对
            </Button>
          )}
          {retry && (
            <Button
              type="primary"
              loading={running}
              onClick={() =>
                void execute(
                  retry,
                  '使用原请求下推源单 ' +
                    number +
                    '（业务日期 ' +
                    retry.businessDate +
                    '）。若已成功，将返回原单据。若首次执行成功，将按原规则生成单据并执行已配置的反写。',
                )
              }
            >
              按原请求重试
            </Button>
          )}
          {!pending && (
            <Button type="primary" loading={running} disabled={!canPush} onClick={push}>
              {selected?.distribution ? '下一步' : draw ? '生成草稿' : '下推'}
            </Button>
          )}
        </>
      }
    >
      {pending ? (
        <Alert
          type="warning"
          showIcon
          title="上次下推结果待核对"
          description={
            '业务日期 ' +
            pending.businessDate +
            '，规则 ' +
            pending.ruleId +
            ' V' +
            pending.publishedVersion +
            '，请求标识 ' +
            pending.requestId +
            (retry?.quantities
              ? '，已选 ' + retry.quantities.length + ' 条源行，重试沿用原数量'
              : '') +
            (retry
              ? '。可按原请求重试，也可关闭后在上下游核对目标单据。'
              : '。原行选择和数量未保留，无法直接重试。请先在源单的上下游中核对是否已生成目标单据，再结束核对。')
          }
        />
      ) : (
        <Flex vertical gap="middle">
          <Form layout="vertical" variant="underlined" className="sm-edit-form">
            <FormFieldGrid maxColumns={1}>
              <FormFieldCell>
                <Form.Item label="业务日期" className="sm-edit-field-content" required>
                  <BeijingDatePicker
                    className="sm-edit-control-full"
                    aria-label="业务日期"
                    value={date}
                    allowClear={false}
                    format={DATE_FORMAT}
                    onChange={(next) => {
                      if (!next) return;
                      setSelection(undefined);
                      setChoice(undefined);
                      setDate(next);
                    }}
                  />
                </Form.Item>
              </FormFieldCell>
            </FormFieldGrid>
          </Form>
          {error ? (
            <RequestErrorState error={error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<PushOption>
              rowKey={optionKey}
              size="small"
              loading={query.isPending || query.isFetching}
              pagination={{
                pageSize: 8,
                hideOnSinglePage: true,
                showSizeChanger: false,
              }}
              dataSource={options}
              locale={{
                emptyText: draw
                  ? '所选规则当前不可用，请核对业务日期、单据状态、已有下游或返回重选'
                  : '没有可用的下推规则，请核对业务日期、单据状态和已有下游单据',
              }}
              rowSelection={{
                type: 'radio',
                selectedRowKeys: selected ? [optionKey(selected)] : [],
                onSelect: (row) => setChoice(optionKey(row)),
                getCheckboxProps: (row) => ({ 'aria-label': row.name }),
              }}
              onRow={(row) => ({ onClick: () => setChoice(optionKey(row)) })}
              columns={[
                { title: '目标单据', dataIndex: 'targetName', ellipsis: true },
                { title: '转换规则', dataIndex: 'name', ellipsis: true },
                {
                  title: '版本',
                  dataIndex: 'publishedVersion',
                  ellipsis: true,
                  width: 72,
                  render: (value: number) => 'V' + value,
                },
                {
                  title: '反写源单',
                  dataIndex: 'hasWriteback',
                  ellipsis: true,
                  width: 90,
                  render: (value: boolean) => (value ? '是' : '否'),
                },
                {
                  title: '允许重复下推',
                  dataIndex: 'allowRepeat',
                  ellipsis: true,
                  width: 120,
                  render: (value: boolean) => (value ? '是' : '否'),
                },
              ]}
            />
          )}
          {counted && selected && !error && (
            <QuantitySelection
              entries={entries}
              value={quantities}
              disabled={!ready}
              error={quantityError}
              onChange={(value) => setSelection({ option: selected, value })}
              refreshing={query.isFetching}
              onRefresh={() => void query.refetch()}
            />
          )}
        </Flex>
      )}
    </AppModal>
  );
}
