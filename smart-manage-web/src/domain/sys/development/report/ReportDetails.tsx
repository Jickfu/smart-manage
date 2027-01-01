import { useEffect, useEffectEvent, useState } from 'react';
import { ApiError } from '@/api/ApiError';
import { isResourceUnavailable } from '@/api/queryErrorFeedback';
import { Button, Table, Tag } from 'antd';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { openBusinessBill } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';
import { reportApi } from './api';
import { displayTotal, reportGroupName, statusName } from './reportDisplay';
import type { ReportResult, ReportRow, ReportStatus } from './types';
import { useReportScope } from './useReport';

interface Props {
  result: ReportResult;
  groupKey: string;
  status?: ReportStatus;
  onClose: () => void;
  onStale: () => void;
}

export default function ReportDetails({ result, groupKey, status, onClose, onStale }: Props) {
  const feedback = useOperationFeedback();
  const scope = useReportScope();
  const { definition, version, startDate, endDate } = result;
  const [pagination, setPagination] = useState({ pageNum: 1, pageSize: 10 });
  const params = {
    reportKey: definition.reportKey,
    version,
    startDate,
    endDate,
    status,
    groupKey,
    ...pagination,
  };
  const query = useHomeQuery({
    queryKey: [...scope, 'details', params],
    queryFn: ({ signal }) => reportApi.details(params, signal),
    gcTime: 0,
    staleTime: 0,
    retry: false,
  });
  const stale = useEffectEvent(onStale);
  useEffect(() => {
    const error = query.error;
    if (
      isResourceUnavailable(error) ||
      (error instanceof ApiError && (error.apiCode === 100409 || error.httpStatus === 409))
    )
      stale();
  }, [query.error]);
  const data = query.isSuccess && !query.isFetching ? query.data : undefined;
  if (data) {
    const last = Math.max(1, Math.ceil(data.total / pagination.pageSize));
    if (pagination.pageNum > last) setPagination({ ...pagination, pageNum: last });
  }
  async function open(id: string) {
    const result = await openBusinessBill({ objectKey: definition.objectKey, id, editable: false });
    if (result.status === 'menu-opened') onClose();
    if (result.status === 'failed') feedback.fromError(result.error, '打开单据失败');
    if (result.status === 'capacity-exceeded') feedback.warning(retainedPageLimitMessage());
  }
  return (
    <AppModal
      open
      title={definition.name + ' · ' + reportGroupName(definition, groupKey)}
      width={898}
      bodyMode="fixed"
      onCancel={onClose}
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      {query.error ? (
        <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Table<ReportRow>
          size="small"
          loading={!data}
          dataSource={data?.records ?? []}
          rowKey="id"
          pagination={{
            current: pagination.pageNum,
            pageSize: pagination.pageSize,
            total: data?.total ?? 0,
            showSizeChanger: true,
            showTotal: (total) => '共 ' + total + ' 张单据',
            onChange: (pageNum, pageSize) => setPagination({ pageNum, pageSize }),
          }}
          columns={[
            {
              title: '单据编号',
              dataIndex: 'number',
              ellipsis: true,
              render: (number: string, row) => (
                <Button type="link" size="small" onClick={() => void open(row.id)}>
                  {number}
                </Button>
              ),
            },
            { title: '业务日期', dataIndex: 'bizDate', width: 135, ellipsis: true },
            {
              title: '单据状态',
              dataIndex: 'status',
              width: 110,
              render: (value: string) => (
                <Tag color={standardBillStatusCatalog.get(value)?.color}>{statusName(value)}</Tag>
              ),
            },
            {
              title: definition.unit ? '数值（' + definition.unit + '）' : '数值',
              dataIndex: 'value',
              hidden: !definition.fieldId,
              width: 222,
              align: 'right',
              ellipsis: true,
              render: displayTotal,
            },
          ]}
        />
      )}
    </AppModal>
  );
}
