import { useState } from 'react';
import { Button, Pagination, Table } from 'antd';
import { hashKey, useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import {
  availableDetails,
  availableFields,
  parseCondition,
  previewCondition,
} from '../design/model';
import type { Business } from '../design/types';
import { managementApi } from './api';
import { managementKeys } from './queryKeys';
import type { Binding, BindingChange, BindingSnapshot } from './types';
import '../design/flow.css';

const operations = { CREATE: '新建', EDIT: '修改', ENABLE: '启用', DISABLE: '停用' };
const pageSize = 10;

function describe(snapshot: BindingSnapshot, businesses: Business[]) {
  const business = businesses.find((item) => item.key === snapshot.businessType);
  const condition = snapshot.condition?.trim() ? parseCondition(snapshot.condition) : undefined;
  const organization = snapshot.orgId
    ? (snapshot.orgName ?? snapshot.orgId) + (snapshot.includeChildren ? '（含下级）' : '')
    : '全部组织';
  return [
    { label: '方案名称', value: snapshot.name },
    {
      label: '业务单据',
      value: business?.name ?? snapshot.businessType,
      id: snapshot.businessType,
    },
    {
      label: '流程版本',
      value: snapshot.definitionName + ' V' + snapshot.publishedVersion,
      id: snapshot.releaseId,
    },
    { label: '适用组织', value: organization, id: snapshot.orgId },
    {
      label: '启动条件',
      value: previewCondition(condition, availableFields(business), availableDetails(business)),
      // 字段可能同名，按规则结构比较；仅在显示文字相同时附上使用字段编码的预览。
      signature: hashKey([condition]),
      id: previewCondition(condition),
    },
    { label: '优先级', value: String(snapshot.priority) },
    { label: '状态', value: snapshot.enabled ? '已启用' : '已停用' },
  ];
}

// 对比仅使用服务端成对返回的连续修订，不能跨过无权限的历史记录寻找前值。
function changes(record: BindingChange, businesses: Business[]) {
  const before = record.before && describe(record.before, businesses);
  const rows = describe(record.after, businesses).map((field, index) => {
    const previous = before?.[index];
    const sameLabel = previous?.value === field.value;
    if (sameLabel && previous?.id === field.id) {
      if (previous?.signature === field.signature) return null;
      return (
        <div key={field.label}>
          <span className="sm-wf-hint">{field.label}</span> {field.value}（条件结构已修改）
        </div>
      );
    }
    return (
      <div key={field.label}>
        <span className="sm-wf-hint">{field.label}</span>{' '}
        {previous && (
          <>
            {previous.value}
            {sameLabel && previous.id && '（' + previous.id + '）'} →{' '}
          </>
        )}
        {field.value}
        {sameLabel && field.id && '（' + field.id + '）'}
      </div>
    );
  });
  return (
    <>
      {!before && record.operation !== 'CREATE' && (
        <div className="sm-wf-hint">上次修订不可见，仅显示本次内容</div>
      )}
      {rows.some(Boolean) ? rows : '方案内容未变化'}
    </>
  );
}

interface Props {
  selected: Binding;
  businesses: Business[];
  onClose: () => void;
}

export function BindingHistory({ selected, businesses, onClose }: Props) {
  const [pageNum, setPageNum] = useState(1);
  const params = { bindingId: selected.id, pageNum, pageSize };
  const history = useQuery({
    queryKey: managementKeys.history(params),
    queryFn: () => managementApi.history(params),
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(history);
  return (
    <AppModal
      title={'变更历史 · ' + selected.name + '（方案标识 ' + selected.id + '）'}
      open
      width={900}
      bodyMode="fixed"
      onCancel={onClose}
      headerExtra={
        !error && (
          <Pagination
            size="small"
            current={pageNum}
            total={history.data?.total}
            pageSize={pageSize}
            onChange={setPageNum}
            showSizeChanger={false}
            hideOnSinglePage
          />
        )
      }
      footer={
        <Button type="primary" onClick={onClose}>
          关闭
        </Button>
      }
    >
      <div className="sm-wf-dialog" key={pageNum}>
        {error ? (
          <RequestErrorState error={error} onRetry={() => void history.refetch()} />
        ) : (
          <Table<BindingChange>
            size="small"
            tableLayout="fixed"
            pagination={false}
            rowKey="id"
            dataSource={history.data?.records}
            loading={history.isPending}
            columns={[
              { title: '变更时间', dataIndex: 'changeTime', width: 152 },
              {
                title: '操作人',
                width: 95,
                render: (_, record) => record.actorName ?? record.actorId,
              },
              { title: '修订号', dataIndex: 'revision', width: 65 },
              { title: '操作', width: 60, render: (_, record) => operations[record.operation] },
              { title: '变更内容', render: (_, record) => changes(record, businesses) },
            ]}
          />
        )}
      </div>
    </AppModal>
  );
}
