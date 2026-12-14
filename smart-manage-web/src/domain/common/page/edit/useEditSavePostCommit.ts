import { useQueryClient, type QueryKey } from '@tanstack/react-query';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { OperationType, type PageComponentProps } from '../types';
import {
  getEditSavePostCommitFeedback,
  refreshEditQueries,
  runEditSavePostCommit,
} from './editSavePostCommit';
import { useEditTabLifecycle } from './useEditTabLifecycle';

/** 远端保存成功后分别同步页签和领域缓存，关闭页签不应阻止列表刷新。 */
export function useEditSavePostCommit(
  props: PageComponentProps,
  queryKey: QueryKey | ((savedId: string) => readonly QueryKey[]),
) {
  const { isAddNew, promoteToPersistedTab, exit } = useEditTabLifecycle(props);
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const afterSave = async (
    savedId: string,
    successMessage?: string,
    nextOperation: OperationType.EDIT | OperationType.VIEW = OperationType.EDIT,
  ) => {
    const result = await runEditSavePostCommit({
      syncTab: () => promoteToPersistedTab(savedId, nextOperation),
      refreshCache: () =>
        refreshEditQueries(
          queryClient,
          typeof queryKey === 'function' ? queryKey(savedId) : [queryKey],
        ),
    });
    const summary = getEditSavePostCommitFeedback(result, isAddNew);
    feedback[summary.type](
      result === 'success' && successMessage ? successMessage : summary.message,
    );
  };
  return { isAddNew, afterSave, exit };
}
