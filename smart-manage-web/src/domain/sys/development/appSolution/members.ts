import { resourceName } from '../delivery/resources';
import type { Catalog, Member, Members, Step } from './types';

export type Resource = Member & {
  kind: Exclude<Step['kind'], 'HOME'>;
  identity: string;
  rules?: string[];
  missing?: boolean;
  managedElsewhere?: boolean;
};

export const memberLimit = 100;

export function billApplication(key: string) {
  return key.split('.').slice(0, 2).join('.');
}

// 制品内同码资源按类型区分，流程换版仍是同一个成员。
export function memberKey(item: Pick<Step, 'kind' | 'key'>) {
  return item.kind + ':' + item.key;
}

// 流程编码允许包含分隔符，唯一的版本后缀只用于参照框和表格中的行身份。
function flowIdentity(key: string, version: number) {
  return 'FLOW:' + key + ':' + version;
}

export function applicationResources(
  catalog: Catalog,
  application: string,
  previous: Record<string, number> = {},
): Resource[] {
  const bills = catalog.bills.filter((item) => billApplication(item.key) === application);
  const keys = new Set(
    bills.filter((item) => item.objectKind !== 'MASTER_DATA').map((item) => item.key),
  );
  const rules = catalog.rules.filter(
    (item) =>
      item.source &&
      item.target &&
      (keys.has(item.source) || item.source === item.codeKey) &&
      (keys.has(item.target) || item.target === item.codeKey) &&
      (keys.has(item.source) || keys.has(item.target)),
  );
  const resources: Resource[] = [
    ...bills.map((item) => ({ ...item, kind: 'BILL' as const, identity: 'BILL:' + item.key })),
    ...rules.map((item) => ({ ...item, kind: 'RULE' as const, identity: 'RULE:' + item.key })),
    ...catalog.reports
      .filter(
        (item) =>
          billApplication(item.key) === application &&
          !!item.source &&
          (item.codeKey === item.source || keys.has(item.source)),
      )
      .map((item) => ({ ...item, kind: 'REPORT' as const, identity: 'REPORT:' + item.key })),
    ...(catalog.prints ?? [])
      .filter((item) => billApplication(item.key) === application)
      .map((item) => ({ ...item, kind: 'PRINT' as const, identity: 'PRINT:' + item.key })),
    ...catalog.flows
      .filter((item) => keys.has(item.source))
      .map((item) => ({
        ...item,
        kind: 'FLOW' as const,
        identity: flowIdentity(item.key, item.version),
        changed: false,
      })),
  ];
  const managed = new Set(catalog.managed);
  for (const item of resources) {
    const identity = memberKey(item);
    if (managed.has(identity) && !previous[identity]) item.managedElsewhere = true;
  }
  return resources;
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
    ...selected.reports.map((key) => restore('REPORT', key)),
    ...(selected.prints ?? []).map((key) => restore('PRINT', key)),
    ...(selected.flows ?? []).map((item) => restore('FLOW', item.key, item.version)),
  ];
}

type Dependency = {
  kind: 'BILL' | 'RULE' | 'REPORT';
  key: string;
  scope: 'required' | 'reference' | 'code';
};

/** 参照框提示、自动选入和交付核对都按同一份直接依赖区分必选、可外置引用和代码单据。 */
export function resourceDependencies(item: Resource) {
  const result: Dependency[] = [];
  for (const key of [item.source, item.target]) {
    if (key)
      result.push({
        kind: item.printPurpose === 'REPORT' ? 'REPORT' : 'BILL',
        key,
        scope: key === item.codeKey ? 'code' : 'required',
      });
  }
  for (const key of item.rules ?? []) result.push({ kind: 'RULE', key, scope: 'required' });
  for (const key of item.references ?? []) result.push({ kind: 'BILL', key, scope: 'reference' });
  return result;
}

export function memberSelection(rows: readonly Resource[], options: Resource[]): Members {
  const bills = new Set(rows.filter((item) => item.kind === 'BILL').map((item) => item.key));
  const rules = new Set(rows.filter((item) => item.kind === 'RULE').map((item) => item.key));
  const reports = new Set(rows.filter((item) => item.kind === 'REPORT').map((item) => item.key));
  const prints = rows.filter((item) => item.kind === 'PRINT');
  const flows = rows.filter((item) => item.kind === 'FLOW');
  function includeRequired(item: Resource) {
    for (const dependency of resourceDependencies(item)) {
      if (dependency.scope !== 'required') continue;
      const keys =
        dependency.kind === 'RULE' ? rules : dependency.kind === 'REPORT' ? reports : bills;
      keys.add(dependency.key);
    }
  }
  // 先收集每个指定流程版本的依赖，再补齐规则两端单据。缺失的规则保留编码，供确认时定位。
  prints.forEach(includeRequired);
  for (const report of options) {
    if (report.kind === 'REPORT' && reports.has(report.key)) includeRequired(report);
  }
  flows.forEach(includeRequired);
  for (const rule of options) {
    if (rule.kind === 'RULE' && rules.has(rule.key)) includeRequired(rule);
  }
  return {
    bills: [...bills],
    rules: [...rules],
    reports: [...reports],
    ...(prints.length ? { prints: prints.map((item) => item.key) } : {}),
    flows: flows.map(({ key, version }) => ({ key, version })),
  };
}

/** 只在用户主动加入时收集本应用的资料依赖。另一个方案已管理的资料可继续作为包外引用。 */
export function masterDependencies(rows: Resource[], options: Resource[]) {
  const available = new Map(
    options
      .filter((item) => item.objectKind === 'MASTER_DATA' && !item.managedElsewhere)
      .map((item) => [item.key, item]),
  );
  const selected = new Set(rows.filter((item) => item.kind === 'BILL').map((item) => item.key));
  const additions: Resource[] = [];
  const pending = new Set(rows.flatMap((item) => item.references ?? []));
  for (const key of pending) {
    const item = available.get(key);
    if (!item || selected.has(key)) continue;
    additions.push(item);
    item.references?.forEach((reference) => pending.add(reference));
  }
  return additions;
}

export function selectionError(rows: Resource[]) {
  if (!rows.length) return '请至少选择一项已发布的单据或基础资料';
  if (rows.length > memberLimit) return '方案成员不能超过 ' + memberLimit + ' 项';
  const missing = rows.find((item) => item.missing);
  if (missing) return resourceName(missing) + '「' + missing.key + '」在目录中不可用，请核对后调整';
  const occupied = rows.find((item) => item.managedElsewhere);
  if (occupied)
    return (
      resourceName(occupied) +
      '「' +
      occupied.key +
      '」已由其他方案管理，请移除它和依赖它的必选成员'
    );
  const selected = new Set<string>();
  for (const item of rows) {
    if (item.kind !== 'FLOW') continue;
    if (selected.has(item.key)) return '流程「' + item.key + '」只能选择一个发布版本';
    selected.add(item.key);
  }
  // 外部重新发布规则后，两端可能已变更。仅在用户确认选择时补齐，不在刷新时改写草稿。
  const required = memberSelection(rows, rows);
  if (
    required.bills.length +
      required.rules.length +
      required.reports.length +
      (required.prints?.length ?? 0) +
      selected.size >
    rows.length
  )
    return '依赖的单据、报表或转换规则未选全，请重新选择成员并确认';
  if (!required.bills.length) return '请至少选择一项已发布的单据或基础资料';
}

export function publicationVersions(rows: Resource[], directory = false) {
  // 包含报表、流程或目录时全体成员使用类型前缀。首页随目录摘要确认，无需单独指定版本。
  const typed =
    directory ||
    rows.some((item) => item.kind === 'FLOW' || item.kind === 'REPORT' || item.kind === 'PRINT');
  return Object.fromEntries(rows.map((item) => [typed ? memberKey(item) : item.key, item.version]));
}
