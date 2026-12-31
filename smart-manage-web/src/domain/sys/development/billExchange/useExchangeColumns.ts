import { useQuery } from '@tanstack/react-query';
import { useUserStore } from '@/stores/user';
import type { DataExportLayout } from '@/domain/common/dataExchange/DataExchangeActions';
import { billExchangeApi } from './api';
import type { ExchangeRevision } from './types';

/** 可选字段依赖当前权限，重新打开时重新获取，同一次编辑保留原有模板和列顺序。 */
export function useExchangeColumns(revision: ExchangeRevision, layout: DataExportLayout) {
  const userId = useUserStore((state) => state.userInfo?.id);
  return useQuery({
    queryKey: ['sys', 'billExchange', 'columns', userId, revision, layout],
    queryFn: ({ signal }) => billExchangeApi.columns(revision, layout, signal),
    meta: { errorPresentation: 'local' },
    gcTime: 0,
    refetchOnMount: 'always',
    refetchOnWindowFocus: false,
    refetchOnReconnect: false,
  });
}
