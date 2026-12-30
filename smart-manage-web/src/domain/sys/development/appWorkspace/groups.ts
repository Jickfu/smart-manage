import type { WorkspaceGroup } from './types';

export const ALL = 'all';
export const UNGROUPED = 'ungrouped';

export function groupFilter(key: string) {
  if (key === UNGROUPED) return { ungrouped: true };
  return key === ALL ? {} : { groupId: key };
}

interface GroupNode {
  key: string;
  value: string;
  title: string;
  children?: GroupNode[];
}

export function groupTree(groups: WorkspaceGroup[], keyword = '', excludedId?: string) {
  const children = new Map<string | null, WorkspaceGroup[]>();
  for (const group of groups) {
    const parentId = group.parentId ?? null;
    const siblings = children.get(parentId) ?? [];
    siblings.push(group);
    children.set(parentId, siblings);
  }
  const search = keyword.trim().toLowerCase();
  // 过滤时保留命中节点的上级路径；修改上级时排除当前节点的整棵子树。
  function collect(parentId: string | null): GroupNode[] {
    const nodes: GroupNode[] = [];
    for (const group of children.get(parentId) ?? []) {
      if (group.id === excludedId) continue;
      const nested = collect(group.id);
      if (
        !nested.length &&
        ![group.name, group.number].some((item) => item.toLowerCase().includes(search))
      )
        continue;
      nodes.push({ key: group.id, value: group.id, title: group.name, children: nested });
    }
    return nodes;
  }
  return collect(null);
}
