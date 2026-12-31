import { createContext } from 'react';
import type { FormInstance } from 'antd';
import { billApi } from './api';
import type { BillField, BillOption, BillRecord, BillVersion } from './types';

export type ApplyReferenceDefaults = (
  form: FormInstance,
  entity: string,
  source: BillField,
  option: BillOption,
  rowIndex?: number,
) => void;

/** 同一个编辑页同一轮渲染的明细按字段和过滤条件合并，批量结果仍按每行原有的 ID 顺序返回。 */
export function createReferenceResolver(published: BillVersion) {
  const pending = new Map<string, { ids: Set<string>; result: Promise<Map<string, BillOption>> }>();
  return async (fieldId: string, filterValue: unknown, ids: string[]) => {
    const key = JSON.stringify([fieldId, filterValue]);
    let batch = pending.get(key);
    if (!batch) {
      const unique = new Set<string>();
      const result = Promise.resolve().then(async () => {
        pending.delete(key);
        const requested = [...unique];
        const options = new Map<string, BillOption>();
        for (let start = 0; start < requested.length; start += 100) {
          const page = await billApi.referenceOptions(published, fieldId, {
            filterValue,
            ids: requested.slice(start, start + 100),
            pageNum: 1,
            pageSize: 100,
          });
          for (const option of page.records) options.set(option.id, option);
        }
        return options;
      });
      batch = { ids: unique, result };
      pending.set(key, batch);
    }
    ids.forEach((id) => batch.ids.add(id));
    const records = await batch.result;
    return ids.flatMap((id) => records.get(id) ?? []);
  };
}

export const ReferenceResolutionContext = createContext<{
  previous?: BillRecord;
  examples?: ReadonlyMap<string, BillOption[]>;
  resolve?: ReturnType<typeof createReferenceResolver>;
  apply?: ApplyReferenceDefaults;
} | null>(null);
