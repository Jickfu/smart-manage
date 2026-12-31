import { createContext } from 'react';
import type { BillUiAction } from '@/domain/common/registry/domainExtensions';

export type BillControlEvent = BillUiAction & {
  event: string;
  /** 行删除后不能按旧索引读取下一行。快照只供分派器读取已声明的参数。 */
  snapshot?: Record<string, unknown>;
};
export type BillEventDispatch = (action: BillControlEvent) => boolean;
export const BillEventContext = createContext<BillEventDispatch>(() => true);
