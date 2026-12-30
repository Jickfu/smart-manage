import type { ReactNode } from 'react';
import { Alert, Button, Spin } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { appSolutionApi } from './api';
import { ResultDetails } from './PlanDetails';
import { appSolutionKeys } from './queryKeys';
import './appSolution.css';

export function ExecutionDialog({
  onClose,
  loading,
  children,
  onRecheck,
}: {
  onClose: () => void;
  loading?: boolean;
  children: ReactNode;
  onRecheck?: () => void;
}) {
  return (
    <AppModal
      title="方案执行结果"
      open
      width={1080}
      bodyMode="fixed"
      closeDisabled={loading}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={loading} onClick={onClose}>
            关闭
          </Button>
          {onRecheck && (
            <Button type="primary" loading={loading} onClick={onRecheck}>
              重新核对候选
            </Button>
          )}
        </>
      }
    >
      <div className="sm-solution-plan">{children}</div>
    </AppModal>
  );
}

/** 已安装的候选只展示执行当时的版本和实际审批方案，不再按当前环境重新试算。 */
export function ExecutionRecord({
  requestId,
  onClose,
}: {
  requestId: string;
  onClose: () => void;
}) {
  const query = useQuery({
    queryKey: appSolutionKeys.execution(requestId),
    queryFn: ({ signal }) =>
      appSolutionApi.historyPage({ pageNum: 1, pageSize: 20, keyword: requestId }, signal),
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);
  const run = query.data?.records.find((item) => item.requestId === requestId);
  return (
    <ExecutionDialog onClose={onClose}>
      {error ? (
        <RequestErrorState error={error} onRetry={() => void query.refetch()} />
      ) : query.isPending ? (
        <Spin />
      ) : run ? (
        <ResultDetails data={run} />
      ) : (
        <Alert type="warning" showIcon title="未找到该候选的执行记录" description={requestId} />
      )}
    </ExecutionDialog>
  );
}
