import type { TreeDataNode } from 'antd';
import type { BillObjectSummary } from './types';

export function scopeKeys(row: BillObjectSummary) {
  return ['domain:' + row.domain, 'app:' + row.domain + '.' + row.app] as const;
}

export function directory(records: BillObjectSummary[]) {
  const domains = new Map<string, { key: string; title: string; children: TreeDataNode[] }>();
  const apps = new Set<string>();
  for (const row of records) {
    const [domainKey, appKey] = scopeKeys(row);
    if (apps.has(appKey)) continue;
    let domain = domains.get(domainKey);
    if (!domain) {
      domain = { key: domainKey, title: row.domainName, children: [] };
      domains.set(domainKey, domain);
    }
    domain.children.push({ key: appKey, title: row.appName, isLeaf: true });
    apps.add(appKey);
  }
  const treeData = [{ key: 'all', title: '全部业务对象', children: [...domains.values()] }];
  return { treeData, scopes: new Set(['all', ...domains.keys(), ...apps]) };
}
