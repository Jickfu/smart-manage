import type { Business } from './types';

type CatalogNode = { key: string; title: string; children?: CatalogNode[] };

/** 按功能目录归属组织已接入的单据。同一功能可能接入多种单据，不能只保留第一种。 */
export function businessCatalog(businesses: Business[]) {
  const root: CatalogNode = { key: 'all', title: '全部业务单据' };
  const scopes = new Map<string, { node: CatalogNode; types: string[] }>();
  const sorted = [...businesses].sort(
    (first, second) =>
      first.domainSeq - second.domainSeq ||
      first.domainId.localeCompare(second.domainId) ||
      first.appSeq - second.appSeq ||
      first.appId.localeCompare(second.appId) ||
      first.featureSeq - second.featureSeq ||
      first.featureId.localeCompare(second.featureId) ||
      first.key.localeCompare(second.key),
  );
  for (const business of sorted) {
    let parent = root;
    for (const level of ['domain', 'app', 'feature'] as const) {
      const key = level + ':' + business[`${level}Id`];
      let scope = scopes.get(key);
      if (!scope) {
        scope = { node: { key, title: business[`${level}Name`] }, types: [] };
        (parent.children ??= []).push(scope.node);
        scopes.set(key, scope);
      }
      scope.types.push(business.key);
      parent = scope.node;
    }
  }
  return {
    treeData: [root],
    // 只有显式的全部范围可以省略过滤参数，已失效的选择应得到空结果。
    businessTypes: (scope?: string) =>
      scope === 'all' ? undefined : (scopes.get(scope ?? '')?.types ?? []),
    scopeKey: sorted.map(({ key, domainId, appId, featureId }) => [
      key,
      domainId,
      appId,
      featureId,
    ]),
  };
}
