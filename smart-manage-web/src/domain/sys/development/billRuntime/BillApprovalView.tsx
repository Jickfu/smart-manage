import { ApiError } from '@/api/ApiError';
import BillApprovalPage from '@/domain/common/bill/BillApprovalPage';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { billApi, type BillApproval } from './api';
import { billSections, billAttachmentSections } from './billSections';
import { initialBillValues } from './billValues';
import { billQueryKeys } from './queryKeys';

function describe({ definition, record, publishedVersion }: BillApproval) {
  return {
    title: definition.name + '审批 · 提交版本 V' + publishedVersion,
    initialValues: initialBillValues(definition, record.bizDate, record),
    // 直接回放本轮冻结的布局、明细和引用名称，不加载最新定义、不执行界面插件。
    sections: [
      ...billSections(definition, record.billStatus),
      ...billAttachmentSections(definition, { record }),
    ],
  };
}

export default function BillApprovalView(props: DomainViewProps) {
  const objectKey = props.context?.businessType;
  return (
    <BillApprovalPage
      {...props}
      queryKey={[...billQueryKeys.all, 'snapshot', objectKey]}
      load={async (id, instanceId, fromBill) => {
        if (objectKey) {
          const snapshot = await billApi.approval(objectKey, id, instanceId, fromBill);
          if (snapshot.definition.objectKey === objectKey && snapshot.record.id === id)
            return snapshot;
        }
        throw new ApiError({ source: 'PROTOCOL', message: '本轮审批材料与业务单据不匹配' });
      }}
      describe={describe}
    />
  );
}
