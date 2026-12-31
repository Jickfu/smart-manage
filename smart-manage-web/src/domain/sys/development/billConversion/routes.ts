import type { TreeDataNode } from 'antd';
import { scopeKeys } from '../billObject/directory';
import type { BillObjectSummary } from '../billObject/types';
import type { ListQuery, Route, RuleSummary } from './types';

export function eligible(
  object: Pick<BillObjectSummary, 'operations' | 'supportsPushReceipt'>,
  role: 'source' | 'target',
) {
  return role === 'source'
    ? object.operations.includes('QUERY') && object.operations.includes('READ')
    : object.supportsPushReceipt !== false &&
        object.operations.includes('CREATE_DRAFT') &&
        object.operations.includes('PREPARE_DRAFT');
}

export function dependencyState(row: RuleSummary, objects: Map<string, BillObjectSummary>) {
  const source = objects.get(row.sourceKey);
  const target = objects.get(row.targetKey);
  if (!source || !eligible(source, 'source') || !target || !eligible(target, 'target'))
    return '不可用';
  return source.version !== row.sourceVersion || target.version !== row.targetVersion
    ? '待重绑'
    : '正常';
}

type Criteria = Pick<ListQuery, 'domain' | 'app' | 'sourceKey' | 'targetKey'>;

/** 路线属于源对象所在应用，同一对象对可以有多条规则。已卸载的源对象仍可按键打开历史快照。 */
export function routeTree(routes: Route[], objects: Map<string, BillObjectSummary>) {
  const nodes = new Map<string, TreeDataNode>();
  const scopes = new Map<string, Criteria>();
  function append(parent: TreeDataNode, key: string, title: string, criteria: Criteria) {
    const existing = nodes.get(key);
    if (existing) return existing;
    const node: TreeDataNode = { key, title };
    nodes.set(key, node);
    scopes.set(key, criteria);
    (parent.children ??= []).push(node);
    return node;
  }
  const root: TreeDataNode = { key: 'all', title: '全部转换规则' };
  scopes.set('all', {});
  for (const { sourceKey, targetKey } of routes) {
    const source = objects.get(sourceKey);
    let parent = root;
    if (source) {
      const [domainKey, appKey] = scopeKeys(source);
      const domain = append(root, domainKey, source.domainName, { domain: source.domain });
      parent = append(domain, appKey, source.appName, { domain: source.domain, app: source.app });
    }
    const sourceNode = append(parent, 'source:' + sourceKey, source?.name ?? sourceKey, {
      sourceKey,
    });
    append(
      sourceNode,
      'route:' + sourceKey + ':' + targetKey,
      objects.get(targetKey)?.name ?? targetKey,
      { sourceKey, targetKey },
    ).isLeaf = true;
  }
  return { treeData: [root], scopes };
}
