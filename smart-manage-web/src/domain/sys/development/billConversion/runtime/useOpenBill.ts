import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { openBusinessBill } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';
import type { RelatedBill } from './types';

export function useOpenBill() {
  const feedback = useOperationFeedback();
  return async (bill: RelatedBill) => {
    const result = await openBusinessBill(bill);
    if (result.status === 'failed') feedback.fromError(result.error, '打开单据失败');
    if (result.status === 'capacity-exceeded') feedback.warning(retainedPageLimitMessage());
    return result.status === 'menu-opened';
  };
}
