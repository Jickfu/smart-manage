import type { Catalog, Member, Members, Step } from './types';

export type Resource = Member & {
  kind: Step['kind'];
  identity: string;
  rules?: string[];
  missing?: boolean;
};

export const memberLimit = 100;

export function billApplication(key: string) {
  return key.split('.').slice(0, 2).join('.');
}

// 流程编码允许包含分隔符，唯一的版本后缀只用于参照框和表格中的行身份。
function flowIdentity(key: string, version: number) {
  return 'FLOW:' + key + ':' + version;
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
    ...catalog.flows
      .filter((item) => keys.has(item.source))
      .map((item) => ({
        ...item,
        kind: 'FLOW' as const,
        identity: flowIdentity(item.key, item.version),
        changed: false,
      })),
  ];
}

export function selectedResources(resources: Resource[], selected: Members): Resource[] {
  const byId = new Map(resources.map((item) => [item.identity, item]));
  // 外部停用、撤销或丢失成员时保留原键，避免下一次普通保存静默移除。
  function restore(kind: Resource['kind'], key: string, version = 0): Resource {
    const identity = kind === 'FLOW' ? flowIdentity(key, version) : kind + ':' + key;
    return (
      byId.get(identity) ?? {
        key,
        identity,
        kind,
        version,
        name: '目录中已不可用',
        changed: false,
        missing: true,
      }
    );
  }
  return [
    ...selected.bills.map((key) => restore('BILL', key)),
    ...selected.rules.map((key) => restore('RULE', key)),
    ...(selected.flows ?? []).map((item) => restore('FLOW', item.key, item.version)),
  ];
}

export function memberSelection(rows: readonly Resource[], options: Resource[]): Members {
  const bills = new Set(rows.filter((item) => item.kind === 'BILL').map((item) => item.key));
  const rules = new Set(rows.filter((item) => item.kind === 'RULE').map((item) => item.key));
  const flows = rows.filter((item) => item.kind === 'FLOW');
  // 先收集每个指定流程版本的依赖，再补齐规则两端单据。缺失的规则保留编码，供确认时定位。
  for (const flow of flows) {
    if (flow.source) bills.add(flow.source);
    flow.rules?.forEach((key) => rules.add(key));
  }
  for (const rule of options) {
    if (rule.kind !== 'RULE' || !rules.has(rule.key)) continue;
    if (rule.source) bills.add(rule.source);
    if (rule.target) bills.add(rule.target);
  }
  return {
    bills: [...bills],
    rules: [...rules],
    flows: flows.map(({ key, version }) => ({ key, version })),
  };
}

export function selectionError(rows: Resource[]) {
  if (!rows.length) return '请至少选择一张已发布单据';
  if (rows.length > memberLimit) return '方案成员不能超过 ' + memberLimit + ' 项';
  const missing = rows.find((item) => item.missing);
  if (missing)
    return resourceName(missing.kind) + '「' + missing.key + '」在目录中不可用，请核对后调整';
  const selected = new Set<string>();
  for (const item of rows) {
    if (item.kind !== 'FLOW') continue;
    if (selected.has(item.key)) return '流程「' + item.key + '」只能选择一个发布版本';
    selected.add(item.key);
  }
  // 外部重新发布规则后，两端可能已变更。仅在用户确认选择时补齐，不在刷新时改写草稿。
  const required = memberSelection(rows, rows);
  if (required.bills.length + required.rules.length + selected.size > rows.length)
    return '依赖的单据或转换规则未选全，请重新选择成员并确认';
}

export function publicationVersions(rows: Resource[]) {
  // 普通包沿用原有确认协议。流程与规则允许同码，含流程包的三类键均带类型。
  const typed = rows.some((item) => item.kind === 'FLOW');
  return Object.fromEntries(
    rows.map((item) => [typed ? item.kind + ':' + item.key : item.key, item.version]),
  );
}

export function resourceName(kind: Step['kind']) {
  return { BILL: '单据', RULE: '转换规则', FLOW: '流程' }[kind];
}
