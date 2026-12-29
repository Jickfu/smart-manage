import { useMemo } from 'react';
import { type QueryKey, useQuery } from '@tanstack/react-query';
import { Button, Spin } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '../component/RequestErrorState';
import EditPage from '../page/edit/EditPage';
import type { EditPageSection } from '../page/edit/editPageSection';
import { OperationType } from '../page/types';
import type { DomainViewProps } from '../registry/domainExtensions';

interface ApprovalPageProps<Detail> extends DomainViewProps {
  queryKey: QueryKey;
  load: (id: string, instanceId: string, fromBill: boolean) => Promise<Detail>;
  describe: (detail: Detail) => {
    title: string;
    initialValues: Record<string, unknown>;
    sections: EditPageSection[];
  };
}

/** 原单和任务中心各用自身的授权入口，始终只读展示本轮提交的材料。 */
export default function BillApprovalPage<Detail>({
  resourceId,
  context,
  active,
  sidePanel,
  unavailableContent,
  headerActions,
  onBack,
  queryKey,
  load,
  describe,
}: ApprovalPageProps<Detail>) {
  const businessId = context?.businessId;
  const fromBill = context?.businessAuthorized === 'true';
  const snapshot = useQuery({
    queryKey: [...queryKey, businessId, resourceId, fromBill],
    queryFn: () => load(businessId!, resourceId!, fromBill),
    enabled: active && Boolean(resourceId && businessId),
    staleTime: 0,
    gcTime: 0,
    refetchOnMount: 'always',
    meta: { errorPresentation: 'local' },
  });
  // 每次进入都要重新核实材料读取权。快照未获确认时，审批意见和流程图也不能展示。
  const detail =
    active && snapshot.isFetchedAfterMount && snapshot.isSuccess && snapshot.fetchStatus === 'idle'
      ? snapshot.data
      : undefined;
  const page = useMemo(() => (detail ? describe(detail) : undefined), [detail, describe]);
  const error = getBlockingQueryError({ error: snapshot.error, data: undefined });
  if (!page)
    return (
      <div>
        <Button onClick={onBack}>返回</Button>
        {unavailableContent}
        {error && !snapshot.isFetching ? (
          <RequestErrorState
            error={error}
            onRetry={() => {
              if (active) void snapshot.refetch();
            }}
          />
        ) : (
          <Spin />
        )}
      </div>
    );
  return (
    <EditPage
      {...page}
      operationType={OperationType.VIEW}
      headerActions={headerActions}
      sidePanel={sidePanel}
      sidePanelLabel="审批功能区"
    />
  );
}
