import { useMemo } from 'react';
import { Button } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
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
    meta: { errorPresentation: 'local-initial' },
  });
  const initialValues = useMemo(
    () =>
      snapshot.data
        ? {
            ...snapshot.data,
            billStatusName: standardBillStatusCatalog.require(snapshot.data.billStatus).label,
          }
        : {},
    [snapshot.data],
  );
  const error = getBlockingQueryError(snapshot);
  if (error)
    return (
      <div>
        <Button onClick={onBack}>返回</Button>
        {unavailableContent}
        <RequestErrorState
          error={error}
          onRetry={() => {
            if (active) void snapshot.refetch();
          }}
        />
      </div>
    );
  return (
    <EditPage
      title="请假审批"
      operationType={OperationType.VIEW}
      initialValues={initialValues}
      loading={isInitialQueryPending(snapshot)}
      headerActions={headerActions}
      sidePanel={snapshot.data ? sidePanel : undefined}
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
              attachments={snapshot.data?.attachments ?? []}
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
