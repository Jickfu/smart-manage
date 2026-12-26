import { useMemo } from 'react';
import { Button, Spin } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import EditPage from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import { OperationType } from '@/domain/common/page/types';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { leaveApi } from './api';
import { leaveFields } from './fields';

const submissionFields = leaveFields.map((field) =>
  field.dataIndex === 'billStatusName' ? { ...field, label: '提交时状态' } : field,
);

export default function LeaveApprovalView({
  resourceId,
  context,
  active,
  sidePanel,
  unavailableContent,
  headerActions,
  onBack,
}: DomainViewProps) {
  const businessId = context?.businessId;
  const businessAuthorized = context?.businessAuthorized === 'true';
  const snapshot = useQuery({
    queryKey: ['demo', 'leave', 'snapshot', businessId, resourceId, businessAuthorized],
    queryFn: () =>
      businessAuthorized
        ? leaveApi.businessApproval(businessId!, resourceId!)
        : leaveApi.approval(businessId!, resourceId!),
    enabled: active && Boolean(resourceId && businessId),
    staleTime: 0,
    refetchOnMount: 'always',
    meta: { errorPresentation: 'local' },
  });
  // 每次进入都要重新核实材料读取权。快照未获确认时，审批意见和流程图也不能展示。
  const detail =
    snapshot.isFetchedAfterMount && snapshot.isSuccess && snapshot.fetchStatus === 'idle'
      ? snapshot.data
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
  const error = getBlockingQueryError({ error: snapshot.error, data: undefined });
  if (!detail)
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
      title="请假审批"
      operationType={OperationType.VIEW}
      initialValues={initialValues}
      headerActions={headerActions}
      sidePanel={sidePanel}
      sidePanelLabel="审批功能区"
      sections={[
        {
          key: 'basic',
          label: '本轮提交的单据详情',
          content: () => <EditFormFields fields={submissionFields} editable={false} />,
        },
        {
          key: 'attachments',
          label: '本轮附件',
          content: () => (
            <BusinessAttachmentPanel
              resourceType="demo.office.leave"
              attachments={detail?.attachments ?? []}
              editable={false}
              onChange={() => undefined}
              onUploadingChange={() => undefined}
            />
          ),
        },
      ]}
    />
  );
}
