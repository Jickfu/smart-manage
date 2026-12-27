import { useQueryClient, type QueryKey } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { getErrorPresentation } from '@/api/errorPresentation';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from './useCommandMutation';

type DeleteTarget = string | { id: string };

/** 每条请求独立提交，不能让首个拒绝中断结果收集或使确认框重放整批。 */
export async function deleteIndividually<Target extends DeleteTarget>(
  targets: readonly Target[],
  remove: (target: Target) => Promise<unknown>,
) {
  const failedIds: string[] = [];
  const unknownIds: string[] = [];
  const deletedIds: string[] = [];
  const missingIds: string[] = [];
  let firstFailure: ReturnType<typeof getErrorPresentation> | undefined;
  // 按选择快照逐条处理，跨页勾选不会一次发出大量并发写请求。
  for (const target of targets) {
    const id = typeof target === 'string' ? target : target.id;
    try {
      await remove(target);
      deletedIds.push(id);
    } catch (error) {
      // 只接受平台请求拒绝和单据状态拒绝。传输中断、协议异常和服务端异常都不能证明删除没有提交。
      if (
        error instanceof ApiError &&
        error.source === 'API' &&
        (error.httpStatus ?? 200) < 500 &&
        error.apiCode !== undefined &&
        ((error.apiCode >= 100400 && error.apiCode < 100500) || error.apiCode === 200001)
      ) {
        // 目标已不存在，不算本次删除成功，也不把不可见记录重新选中。
        if (error.apiCode === 100404) {
          missingIds.push(id);
          continue;
        }
        failedIds.push(id);
        const failure = getErrorPresentation(error);
        if (!failure.suppressed) firstFailure ??= failure;
      } else {
        unknownIds.push(id);
      }
    }
  }
  return { deletedIds, missingIds, failedIds, unknownIds, firstFailure };
}

export function useIndividualDeleteMutation<Target extends DeleteTarget>(
  remove: (target: Target) => Promise<unknown>,
  retainFailed: (ids: string[]) => void,
  detailKey: (id: string) => QueryKey,
  refresh: (affectedIds: string[]) => Promise<unknown>,
) {
  const feedback = useOperationFeedback();
  const queryClient = useQueryClient();
  return useCommandMutation({
    mutationFn: (targets: Target[]) => deleteIndividually(targets, remove),
    onSuccess: async ({ deletedIds, missingIds, failedIds, unknownIds, firstFailure }) => {
      // 直接移除缓存不会通知保活中的详情页。仅重置已消失对象，挂载中的查询重新确认可用性。
      try {
        await Promise.all([
          ...[...deletedIds, ...missingIds].map((id) =>
            queryClient.resetQueries({ queryKey: detailKey(id), exact: true }),
          ),
          refresh([...deletedIds, ...missingIds, ...unknownIds]),
          ...unknownIds.map((id) =>
            queryClient.invalidateQueries({ queryKey: detailKey(id), exact: true }),
          ),
        ]);
      } catch {
        feedback.warning('列表刷新失败，请手动刷新后核对删除结果');
      }
      retainFailed(failedIds);
      const summary =
        `删除成功 ${deletedIds.length} 项，失败 ${failedIds.length} 项` +
        (missingIds.length ? `，已不存在 ${missingIds.length} 项` : '');
      if (unknownIds.length) {
        feedback.error(
          `${summary}，结果待核实 ${unknownIds.length} 项。请核实以下 ID 后再选择：${unknownIds.join('、')}`,
          { autoClose: false },
        );
      } else if (failedIds.length) {
        if (firstFailure) feedback[firstFailure.type](`${summary}。${firstFailure.message}`);
      } else if (missingIds.length) {
        feedback.warning(summary);
      } else {
        feedback.success(`删除成功 ${deletedIds.length} 项`);
      }
    },
  });
}
