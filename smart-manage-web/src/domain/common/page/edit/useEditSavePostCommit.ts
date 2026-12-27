import { useEffect, useState } from 'react';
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
  canView = true,
) {
  const { isAddNew, promoteToPersistedTab, exit } = useEditTabLifecycle(props);
  const queryClient = useQueryClient();
  const feedback = useOperationFeedback();
  const [savedWithoutDetail, setSavedWithoutDetail] = useState(false);
  // 新增与详情可独立授权。调用页先卸载已提交的表单，释放脏数据守卫后再关闭临时页签。
  useEffect(() => {
    if (savedWithoutDetail) void exit();
  }, [exit, savedWithoutDetail]);
  const afterSave = async (
    savedId: string,
    successMessage?: string,
    nextOperation: OperationType.EDIT | OperationType.VIEW = OperationType.EDIT,
  ) => {
    const result = await runEditSavePostCommit({
      syncTab: () => {
        if (isAddNew && !canView) setSavedWithoutDetail(true);
        else promoteToPersistedTab(savedId, nextOperation);
      },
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
  return { isAddNew, afterSave, exit, savedWithoutDetail };
}
