import { useState } from 'react';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { isDeliveryRejected } from './rejected';

/** 协同发布与方案安装共用原请求重试。回执未明时，重放被拒不能证明首次请求未提交。 */
export function useDeliveryCommand<Request extends { requestId: string }, Result>({
  mutationFn,
  onSuccess,
  previousRequest,
}: {
  mutationFn: (request: Request) => Promise<Result>;
  onSuccess: (result: Result) => Promise<void>;
  previousRequest?: Request;
}) {
  const [uncertainId, setUncertainId] = useState<string>();
  const command = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    retry: false,
    mutationFn,
    onSuccess,
    onSettled: (_result, error, { requestId }) => {
      // 应用级确认框可直接重试，不能依赖打开确认框时捕获的执行状态。
      setUncertainId((previous) => {
        if (!error) return undefined;
        const replay = requestId === previous || requestId === previousRequest?.requestId;
        return replay || !isDeliveryRejected(error) ? requestId : undefined;
      });
    },
  });
  let uncertain = command.isIdle ? previousRequest : undefined;
  if (command.isError && command.variables.requestId === uncertainId) uncertain = command.variables;
  return { command, uncertain };
}
