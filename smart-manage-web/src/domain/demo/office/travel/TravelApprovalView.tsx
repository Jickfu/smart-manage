import { useMemo } from 'react';
import { Button } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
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
    meta: { errorPresentation: 'local-initial' },
  });
  const initialValues = useMemo(
    () =>
      query.data
        ? {
            ...query.data,
            billStatusName: standardBillStatusCatalog.require(query.data.billStatus).label,
          }
        : {},
    [query.data],
  );
  const sections = useTravelSections(false, false, 'snapshot');
  const error = getBlockingQueryError(query);
  if (error)
    return (
      <div>
        <Button onClick={onBack}>返回</Button>
        {unavailableContent}
        <RequestErrorState
          error={error}
          onRetry={() => {
            if (active) void query.refetch();
          }}
        />
      </div>
    );
  return (
    <EditPage
      title="出差审批"
      operationType={OperationType.VIEW}
      initialValues={initialValues}
      sections={sections}
      headerActions={headerActions}
      sidePanel={query.data ? sidePanel : undefined}
      sidePanelLabel="审批功能区"
      loading={isInitialQueryPending(query)}
    />
  );
}
