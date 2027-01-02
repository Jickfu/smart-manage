import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { openApp } from '@/services/navigationService';
import { retainedPageLimitMessage } from '@/stores/workbench';

export function useEnterApplication() {
  const feedback = useOperationFeedback();
  return async (appNumber: string) => {
    const result = await openApp(appNumber);
    if (result.status === 'failed') feedback.fromError(result.error, '打开应用失败');
    if (result.status === 'capacity-exceeded') feedback.warning(retainedPageLimitMessage());
    return result.status === 'opened' || result.status === 'activated';
  };
}
