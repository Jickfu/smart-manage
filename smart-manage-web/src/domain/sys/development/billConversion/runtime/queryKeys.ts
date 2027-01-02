import type { QueryClient } from '@tanstack/react-query';
import { billQueryKeys } from '../../billRuntime/queryKeys';
import type { BillIdentity, DrawRule, DrawTarget, PushSource } from './types';

const root = ['sys', 'development', 'billPush'] as const;

export const billPushKeys = {
  drawOptions: (userId: string, target: DrawTarget) =>
    [...root, 'drawOptions', userId, target] as const,
  drawSources: (userId: string, rule: DrawRule) => [...root, 'drawSources', userId, rule] as const,
  allOptions: () => [...root, 'options'] as const,
  options: (source: PushSource) => [...billPushKeys.allOptions(), source] as const,
  distribution: (source: PushSource, records: readonly unknown[], version: string) =>
    [...billPushKeys.allOptions(), 'distribution', source, records, version] as const,
  relations: (bill: BillIdentity) => [...root, 'relations', bill] as const,
};

/** 修改目标单时接口不返回反写涉及的源单。仅标记业务数据过期，后台页签激活时再读，保留发布定义和本地编辑快照。 */
export function invalidateRelatedBills(client: QueryClient) {
  void client.invalidateQueries({
    queryKey: billQueryKeys.records(),
    type: 'inactive',
    refetchType: 'none',
  });
  void client.invalidateQueries({ queryKey: root, refetchType: 'none' });
}
