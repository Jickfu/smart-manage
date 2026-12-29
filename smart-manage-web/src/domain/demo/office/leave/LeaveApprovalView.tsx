import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import BillApprovalPage from '@/domain/common/bill/BillApprovalPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { leaveApi, type LeaveDetail } from './api';
import { leaveFields } from './fields';

const submissionFields = leaveFields.map((field) =>
  field.dataIndex === 'billStatusName' ? { ...field, label: '提交时状态' } : field,
);

function describe(detail: LeaveDetail) {
  return {
    title: '请假审批',
    initialValues: {
      ...detail,
      billStatusName: standardBillStatusCatalog.require(detail.billStatus).label,
    },
    sections: [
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
            attachments={detail.attachments ?? []}
            editable={false}
            onChange={() => undefined}
            onUploadingChange={() => undefined}
          />
        ),
      },
    ],
  };
}

export default function LeaveApprovalView(props: DomainViewProps) {
  return (
    <BillApprovalPage
      {...props}
      queryKey={['demo', 'leave', 'snapshot']}
      load={(id, instanceId, fromBill) =>
        fromBill ? leaveApi.businessApproval(id, instanceId) : leaveApi.approval(id, instanceId)
      }
      describe={describe}
    />
  );
}
