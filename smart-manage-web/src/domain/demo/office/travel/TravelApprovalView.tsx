import { useMemo } from 'react';
import { Button, Spin } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import EditPage from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { travelApi } from './api';
import { useTravelSections } from './useTravelSections';

export default function TravelApprovalView({
  active,
  context,
  resourceId,
  sidePanel,
  unavailableContent,
  headerActions,
  onBack,
}: DomainViewProps) {
  const id = context?.businessId;
  const fromBill = context?.businessAuthorized === 'true';
  const query = useQuery({
    queryKey: ['demo', 'travel', 'snapshot', id, resourceId, fromBill],
    queryFn: () => travelApi.snapshot(id!, resourceId!, fromBill),
    enabled: active && Boolean(id && resourceId),
    staleTime: 0,
    refetchOnMount: 'always',
    meta: { errorPresentation: 'local' },
  });
  // 每次进入都要重新核实材料读取权。快照未获确认时，审批意见和流程图也不能展示。
  const detail =
    query.isFetchedAfterMount && query.isSuccess && query.fetchStatus === 'idle'
      ? query.data
      : undefined;
  const initialValues = useMemo(
    () =>
      detail
        ? {
            ...detail,
            billStatusName: standardBillStatusCatalog.require(detail.billStatus).label,
          }
        : {},
    [detail],
  );
  const sections = useTravelSections(false, false, 'snapshot');
  const error = getBlockingQueryError({ error: query.error, data: undefined });
  if (!detail)
    return (
      <div>
        <Button onClick={onBack}>返回</Button>
        {unavailableContent}
        {error && !query.isFetching ? (
          <RequestErrorState
            error={error}
            onRetry={() => {
              if (active) void query.refetch();
            }}
          />
        ) : (
          <Spin />
        )}
      </div>
    );
  return (
    <EditPage
      title="出差审批"
      operationType={OperationType.VIEW}
      initialValues={initialValues}
      sections={sections}
      headerActions={headerActions}
      sidePanel={sidePanel}
      sidePanelLabel="审批功能区"
    />
  );
}
