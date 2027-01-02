import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Table, Tag } from 'antd';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import AppModal from '@/domain/common/component/AppModal';
import RefSelector from '@/domain/common/component/RefSelector';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { BillRecord } from '../../billRuntime/types';
import { billPushApi } from './api';
import PushDialog from './PushDialog';
import { billPushKeys } from './queryKeys';
import type { DrawOption, DrawRule, DrawSource, DrawTarget } from './types';

interface Props extends DrawTarget {
  userId: string;
  appendTo?: BillRecord;
  onClose: () => void;
}

interface Selection {
  rule: DrawRule;
  sourceKey: string;
  sources: DrawSource[];
}

function SourceSelector({
  target,
  userId,
  option,
  onSelect,
}: {
  target: DrawTarget;
  userId: string;
  option: DrawOption;
  onSelect: (selection: Selection) => void;
}) {
  const { ruleId, publishedVersion, sourceKey, sourceName } = option;
  const rule = { ...target, ruleId, publishedVersion };
  return (
    <RefSelector<DrawSource>
      mode={option.grouped ? 'multiple' : 'default'}
      selectorKey={billPushKeys.drawSources(userId, rule)}
      modalTitle={'选择' + sourceName + '（按完整单号搜索）'}
      displayRender={(row) => row.number}
      fieldNames={{ key: 'id', label: 'number' }}
      fetchFn={({ pageNum, pageSize, keyword }) =>
        billPushApi.drawSources({
          ...rule,
          pageNum,
          pageSize,
          number: keyword?.trim() || undefined,
        })
      }
      columns={[
        { title: '单据编号', dataIndex: 'number' },
        { title: '业务日期', dataIndex: 'bizDate', width: 156 },
        {
          title: '单据状态',
          dataIndex: 'billStatus',
          width: 132,
          render: (_text, record) => {
            const status = standardBillStatusCatalog.get(record.billStatus);
            return status ? <Tag color={status.color}>{status.label}</Tag> : record.billStatus;
          },
        },
      ]}
      trigger={
        <Button type="link" size="small">
          选择源单
        </Button>
      }
      onChange={(source) => {
        if (source && (!Array.isArray(source) || source.length))
          onSelect({ rule, sourceKey, sources: Array.isArray(source) ? source : [source] });
      }}
      footer={({ selectedRecords, cancel, confirm, confirming }) => (
        <>
          <Button disabled={confirming} onClick={cancel}>
            取消
          </Button>
          <Button
            type="primary"
            disabled={!selectedRecords.length}
            loading={confirming}
            onClick={() => void confirm()}
          >
            下一步
          </Button>
        </>
      )}
    />
  );
}

function RuleTable({
  targetKey,
  appendTo,
  expectedOrgId,
  userId,
  onClose,
  onSelect,
}: Props & { onSelect: (selection: Selection) => void }) {
  const target = { targetKey, expectedOrgId };
  const query = useQuery({
    queryKey: billPushKeys.drawOptions(userId, target),
    queryFn: ({ signal }) => billPushApi.drawOptions(target, signal),
    refetchOnMount: 'always',
    gcTime: 0,
    meta: { errorPresentation: 'local' },
  });
  return (
    <AppModal
      open
      title={appendTo ? '追加选单 · ' + appendTo.number : '选单生成 · 选择转换规则'}
      width={960}
      onCancel={onClose}
      footer={<Button onClick={onClose}>取消</Button>}
    >
      {query.error ? (
        <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Table<DrawOption>
          size="small"
          rowKey={(row) => row.ruleId + ':' + row.publishedVersion}
          dataSource={
            query.isFetchedAfterMount
              ? query.data?.filter((item) => !appendTo || item.append)
              : undefined
          }
          loading={query.isPending || query.isFetching}
          pagination={{
            pageSize: 8,
            hideOnSinglePage: true,
            showSizeChanger: false,
          }}
          locale={{
            emptyText: '暂无可用的转换规则，请核对规则发布状态和两端单据权限',
          }}
          columns={[
            { title: '规则名称', dataIndex: 'name', ellipsis: true },
            {
              title: '规则编码',
              dataIndex: 'number',
              width: 150,
              ellipsis: true,
            },
            {
              title: '版本',
              dataIndex: 'publishedVersion',
              width: 72,
              render: (value: number) => 'V' + value,
            },
            {
              title: '源单据名称',
              dataIndex: 'sourceName',
              width: 140,
              ellipsis: true,
            },
            {
              title: '源单据编码',
              dataIndex: 'sourceKey',
              width: 200,
              ellipsis: true,
            },
            {
              title: '操作',
              width: 100,
              render: (_value, option) => (
                <SourceSelector
                  target={target}
                  userId={userId}
                  option={option}
                  onSelect={onSelect}
                />
              ),
            },
          ]}
        />
      )}
    </AppModal>
  );
}

/** 选单仅确定来源。进入确认页后固定目标、规则和发布版本，返回重选时重新核对目录。 */
export default function DrawDialog(props: Props) {
  const [selection, setSelection] = useState<Selection>();
  if (!selection) return <RuleTable {...props} onSelect={setSelection} />;
  const { rule, sourceKey, sources } = selection;
  const source = sources[0]!;

  return (
    <PushDialog
      bill={{
        objectKey: sourceKey,
        id: source.id,
        expectedOrgId: rule.expectedOrgId,
      }}
      userId={props.userId}
      records={sources}
      appendTo={props.appendTo}
      number={sources.length > 1 ? sources.length + ' 张源单' : source.number}
      version={source.version}
      draw={rule}
      onBack={() => setSelection(undefined)}
      onClose={props.onClose}
    />
  );
}
