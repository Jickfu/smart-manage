import { useQuery } from '@tanstack/react-query';
import request from '@/api/request';
import type { Result } from '@/types/api';
import {
  createPasswordPolicyRule,
  getPasswordPolicyHint,
  type PasswordPolicy,
} from './passwordPolicy';

export const passwordPolicyQueryKey = ['password-policy'] as const;
export function usePasswordPolicy(enabled: boolean) {
  const query = useQuery({
    queryKey: passwordPolicyQueryKey,
    enabled,
    staleTime: 0,
    queryFn: ({ signal }) =>
      request
        .get<
          Result<PasswordPolicy>
        >('/sys/base/login/password/policy', { signal, headers: { 'Cache-Control': 'no-cache' } })
        .then((response) => response.data.data),
  });
  if (enabled && (!query.isSuccess || query.isFetching)) {
    return {
      hint: query.isError ? '密码策略加载失败，提交时将重试' : getPasswordPolicyHint(undefined),
      rule: {
        required: true,
        // 规则不可用时只在提交时重试，避免输入每个字符都发起请求。
        validateTrigger: [],
        validator: async (rule: unknown, value?: string) => {
          if (query.isPaused) throw new Error('密码策略尚未加载，请联网后重试');
          const result = await query.refetch({ cancelRefetch: false });
          if (!result.isSuccess) throw new Error('密码策略加载失败，请重试');
          await createPasswordPolicyRule(result.data).validator(rule, value);
        },
      },
    };
  }
  return { hint: getPasswordPolicyHint(query.data), rule: createPasswordPolicyRule(query.data) };
}
