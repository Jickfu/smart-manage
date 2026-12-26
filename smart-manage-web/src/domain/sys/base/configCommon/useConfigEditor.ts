import { useLayoutEffect, useRef, useState } from 'react';
import type { FormInstance } from 'antd';
import type { UseMutateFunction, UseQueryResult } from '@tanstack/react-query';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';

/** 单例配置页共享编辑快照与命令互斥，表单和各自的保存参数仍由页面负责。 */
export function useConfigEditor<T extends object>(
  appNumber: string,
  tabKey: string,
  query: UseQueryResult<T>,
  writable: boolean,
) {
  const snapshot = useEditSnapshot(query.data);
  const feedback = useOperationFeedback();
  const busy = useRef(false);
  const [pending, setPending] = useState<string>();
  const [refreshRequired, setRefreshRequired] = useState(false);
  useBeforeCloseGuard(appNumber, tabKey, snapshot.editing || Boolean(pending));
  // 保存成功后旧版本已失效，详情刷新失败时只允许重试读取，不能再次提交旧版本。
  const error = getBlockingQueryError({
    error: query.error,
    data: refreshRequired ? undefined : query.data,
  });
  const unavailable = !writable || !query.data || Boolean(error);
  const unavailableRef = useRef(unavailable);
  useLayoutEffect(() => {
    unavailableRef.current = unavailable;
  }, [unavailable]);
  const blocked = unavailable || Boolean(pending);
  const begin = (operation: string) => {
    if (blocked || busy.current) return false;
    busy.current = true;
    setPending(operation);
    return true;
  };
  const finish = () => {
    busy.current = false;
    setPending(undefined);
  };
  const save = async <Values, Result>(
    form: FormInstance<Values>,
    mutate: UseMutateFunction<Result, Error, Values>,
  ) => {
    if (!begin('save')) return;
    try {
      const values = await form.validateFields();
      // 校验期间详情可能被撤权，不得用校验前的权限状态提交。
      if (unavailableRef.current) {
        finish();
        return;
      }
      mutate(values, { onSettled: finish });
    } catch (validationError) {
      finish();
      // 字段校验由表单自行提示，命令失败统一由 useCommandMutation 反馈。
      if (!(validationError as { errorFields?: unknown[] }).errorFields) {
        feedback.fromError(validationError, '表单校验失败');
      }
    }
  };
  const refreshAfterSave = async () => {
    snapshot.release();
    setRefreshRequired(true);
    await query.refetch({ throwOnError: true });
    setRefreshRequired(false);
  };
  const onRetry = async () => {
    const result = await query.refetch();
    if (result.isSuccess) setRefreshRequired(false);
  };
  return {
    data: snapshot.data,
    capture: snapshot.capture,
    save,
    begin,
    finish,
    pending,
    blocked,
    refreshAfterSave,
    shell: {
      loading: isInitialQueryPending(query),
      error,
      onRetry,
      notice:
        snapshot.changed && !pending
          ? {
              key: 'config-version-changed',
              type: 'warning' as const,
              title: '配置已发生变化，请保留当前修改后重新打开核对。',
            }
          : undefined,
    },
  };
}
