import type { PermissionDetailVO, PermissionOwnerVO } from './types';

type CatalogNode = { key: string; title: string; children?: CatalogNode[] };

export function hasPermissionScope(nodes: readonly CatalogNode[], key: string): boolean {
  return nodes.some(
    (node) => node.key === key || (node.children && hasPermissionScope(node.children, key)),
  );
}

/** 同一应用在树上既有汇总范围，也有只含直接归属权限的范围。 */
export function buildPermissionCatalog(rows: readonly PermissionOwnerVO[], includeOwners: boolean) {
  const domains = new Map<string, CatalogNode>();
  const apps = new Map<string, CatalogNode>();
  for (const row of rows) {
    let domain = domains.get(row.domainId);
    if (!domain) {
      domain = { key: 'domain:' + row.domainId, title: row.domainName, children: [] };
      domains.set(row.domainId, domain);
    }
    let application = apps.get(row.appId);
    if (!application) {
      application = { key: 'app:' + row.appId, title: row.appName, children: [] };
      apps.set(row.appId, application);
      domain.children!.push(application);
    }
    if (includeOwners) {
      application.children!.push({
        key: row.featureId ? 'feature:' + row.featureId : 'app-level:' + row.appId,
        title: row.featureName ?? '应用级权限',
      });
    }
  }
  return [
    { key: 'all', title: includeOwners ? '全部权限' : '全部应用', children: [...domains.values()] },
  ];
}

export function permissionScopeParams(key: string) {
  const [type, id] = key.split(':');
  if (type === 'domain') return { domainId: id };
  if (type === 'app') return { appId: id };
  if (type === 'app-level') return { appId: id, appLevel: true };
  if (type === 'feature') return { featureId: id };
  return {};
}

/** 应用和功能来自不同实体，选择行键必须带上归属类型。 */
export function toOwnerOption(owner: Omit<PermissionOwnerVO, 'domainId' | 'domainName'>) {
  return {
    ...owner,
    key: owner.featureId ? 'feature:' + owner.featureId : 'app:' + owner.appId,
    label: owner.appName + ' / ' + (owner.featureName ?? '应用级权限'),
  };
}

export function permissionOwner(detail: PermissionDetailVO) {
  return toOwnerOption({
    appId: detail.app.id,
    appName: detail.app.name,
    appNumber: detail.app.number,
    featureId: detail.feature?.id,
    featureName: detail.feature?.name,
    featureKey: detail.feature?.number,
  });
}

export function ownerIds(owner: ReturnType<typeof toOwnerOption>) {
  return owner.featureId ? { featureId: owner.featureId } : { appId: owner.appId };
}
