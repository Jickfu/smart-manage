import { useMemo } from 'react';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import { getBillListHandler } from '@/domain/common/registry/domainExtensions';
import type { BillDefinition, BillRecord } from './types';

/** 列表事件只能接收声明的业务字段。只有查询前能替换请求参数，权限与固定过滤始终由服务端控制。 */
export function createBillListHandlers(definition?: BillDefinition | null) {
  const fields = definition?.entities[0]?.fields.filter((field) => field.access !== 'HIDDEN') ?? [];
  let error: string | undefined;
  const steps =
    definition?.plugins
      .filter((plugin) => plugin.enabled && plugin.event.startsWith('list.'))
      .map((binding) => {
        const params = Object.entries(binding.bindings).map(
          ([key, id]) => [key, fields.find((field) => field.id === id)?.key] as const,
        );
        let invoke;
        try {
          invoke = getBillListHandler(binding.key)?.create();
          if (!invoke) error = '列表界面插件未部署：' + binding.key;
        } catch {
          error = '列表界面插件初始化失败：' + binding.key;
        }
        return { binding, params, invoke };
      }) ?? [];
  function run(
    event: string,
    records: BillRecord[],
    query?: ListPageQueryParams,
    operation?: string,
  ) {
    let next = query;
    for (const { binding, params, invoke } of steps) {
      if (binding.event !== event) continue;
      if (!invoke) throw new Error('列表界面插件未部署：' + binding.key);
      const rows = records.map((row) =>
        Object.freeze(
          Object.fromEntries(
            params.map(([key, field]) => {
              const value = field ? row.values[field] : null;
              return [key, Array.isArray(value) ? Object.freeze([...value]) : (value ?? null)];
            }),
          ),
        ),
      );
      const result = invoke(
        Object.freeze({
          event,
          ...(operation ? { operation } : {}),
          query: next && Object.freeze({ ...next }),
          records: Object.freeze(rows),
        }),
      );
      if (
        ['list.beforeOpen', 'list.buttonClick', 'list.beforeOperation'].includes(event) &&
        result === false
      )
        return false;
      if (event === 'list.beforeQuery' && result) next = result;
    }
    return next;
  }
  return {
    error,
    notify: (event: string, operation: string, rows: BillRecord[]) =>
      run(event, rows, undefined, operation) !== false,
    beforeQuery: (query: ListPageQueryParams) => run('list.beforeQuery', [], query) || query,
    afterQuery: (rows: BillRecord[]) => {
      run('list.afterQuery', rows);
    },
    selectionChanged: (rows: BillRecord[]) => {
      run('list.selectionChanged', rows);
    },
    beforeOpen: (row: BillRecord) => run('list.beforeOpen', [row]) !== false,
    afterClose: (row: BillRecord) => {
      run('list.afterClose', [row]);
    },
  };
}

export function useBillListHandlers(definition?: BillDefinition | null) {
  return useMemo(() => createBillListHandlers(definition), [definition]);
}
