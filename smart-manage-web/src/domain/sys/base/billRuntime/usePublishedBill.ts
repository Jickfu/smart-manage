import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '@/stores/user';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';

export function usePublishedBill(componentKey: string) {
  const objectKey = componentKey.split('/').slice(0, 3).join('.');
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const query = useQuery({
    queryKey: billQueryKeys.definition(objectKey),
    queryFn: async () => {
      const published = await billApi.definition(objectKey);
      if (published.definition.objectKey !== objectKey)
        throw new Error('返回的单据定义与当前页面不匹配');
      return published;
    },
    meta: { errorPresentation: 'local' },
  });
  // 其他窗口可能切换了组织。保留当前草稿，禁止将它按新组织继续提交。
  if (query.data && query.data.orgId !== orgId) {
    return { ...query, error: createAccessDeniedError('当前组织已变化，请切回原组织后重试') };
  }
  return query;
}
