import { ApiError } from '@/api/ApiError';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { generateUUID } from '@/utils';

/** 只在提交时分配标识，不自动重放运维命令。丢失响应不代表业务没有提交。 */
export function useConsoleExecution<Input, Output extends { requestId: string }>(
  execute: (input: Input, requestId: string) => Promise<Output>,
) {
  return useCommandMutation({
    retry: false,
    networkMode: 'always',
    gcTime: 0,
    mutationFn: async (input: Input) => {
      const requestId = generateUUID();
      try {
        const result = await execute(input, requestId);
        if (result?.requestId === requestId) return { requestId, result };
      } catch (error) {
        // 明确拒绝的请求交由统一反馈。其余情况正常结束原确认框，禁止沿用原确认重试。
        if (
          error instanceof ApiError &&
          error.source === 'API' &&
          (error.httpStatus ?? 200) < 500 &&
          // 请求冲突可能表示同一请求已经受理，必须带回原标识供核对。
          error.apiCode !== 100409 &&
          (error.apiCode ?? 0) < 100500
        ) {
          throw error;
        }
      }
      return { requestId, result: undefined };
    },
  });
}
