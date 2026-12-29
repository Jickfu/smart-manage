import type { Catalog, Member, Members, Step } from './types';

export type Resource = Member & { kind: Step['kind']; identity: string; missing?: boolean };

export const memberLimit = 100;

export function billApplication(key: string) {
  return key.split('.').slice(0, 2).join('.');
}

export function applicationResources(catalog: Catalog, application: string): Resource[] {
  const bills = catalog.bills.filter((item) => billApplication(item.key) === application);
  const keys = new Set(bills.map((item) => item.key));
  const rules = catalog.rules.filter(
    (item) => item.source && item.target && keys.has(item.source) && keys.has(item.target),
  );
  return [
    ...bills.map((item) => ({ ...item, kind: 'BILL' as const, identity: 'BILL:' + item.key })),
    ...rules.map((item) => ({ ...item, kind: 'RULE' as const, identity: 'RULE:' + item.key })),
  ];
}

export function selectedResources(resources: Resource[], selected: Members): Resource[] {
  const byId = new Map(resources.map((item) => [item.identity, item]));
  // 外部停用、撤销或丢失成员时保留原键，避免下一次普通保存静默移除。
  function restore(kind: Resource['kind'], key: string): Resource {
    const identity = kind + ':' + key;
    return (
      byId.get(identity) ?? {
        key,
        identity,
        kind,
        version: 0,
        name: '目录中已不可用',
        changed: false,
        missing: true,
      }
    );
  }
  return [
    ...selected.bills.map((key) => restore('BILL', key)),
    ...selected.rules.map((key) => restore('RULE', key)),
  ];
}

export function memberSelection(rows: Resource[]): Members {
  const bills = new Set(rows.filter((item) => item.kind === 'BILL').map((item) => item.key));
  const rules = rows.filter((item) => item.kind === 'RULE');
  // 规则两端必须与本方案一起交付。勾选规则时一次性加入缺失的源、目标单据。
  for (const rule of rules) {
    if (rule.source) bills.add(rule.source);
    if (rule.target) bills.add(rule.target);
  }
  return { bills: [...bills], rules: rules.map((item) => item.key) };
}

export function selectionError(rows: Resource[]) {
  if (!rows.length) return '请至少选择一张已发布单据';
  if (rows.length > memberLimit) return '方案成员不能超过 ' + memberLimit + ' 项';
  if (rows.some((item) => item.missing)) return '部分成员在目录中不可用，请核对后调整';
  // 外部重新发布规则后，两端可能已变更。仅在用户确认选择时补齐，不在刷新时改写草稿。
  if (memberSelection(rows).bills.length > rows.filter((item) => item.kind === 'BILL').length)
    return '规则依赖的单据未选全，请重新选择成员并确认';
}

export function resourceName(kind: Step['kind']) {
  return kind === 'BILL' ? '单据' : '转换规则';
}
