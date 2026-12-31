import { useState } from 'react';
import { Checkbox, Flex } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { useUserStore } from '@/stores/user';
import type {
  BillVersion,
  MasterDataNode,
  MasterDataTree,
  TreeRange,
  ReferenceTreeSource,
} from './types';
import { billApi } from './api';
import { billQueryKeys } from './queryKeys';

export const ALL_NODES = ':all';
type TreeNode = {
  disabled?: boolean;
  key: string;
  value: string;
  title: string;
  children: TreeNode[];
};

/** 分类只筛选候选，不返回分类本身。若父级不可见，独立展示仍在可见范围内的记录。 */
export function masterTree(nodes: MasterDataNode[], keyword = '', exclude?: string) {
  const entries = new Map<string, TreeNode>();
  for (const row of nodes) {
    entries.set(row.id, {
      key: row.id,
      value: row.id,
      title: row.number + ' · ' + row.name + (row.enabled === false ? '（已停用）' : ''),
      children: [],
    });
  }
  const roots: TreeNode[] = [];
  for (const row of nodes) {
    const node = entries.get(row.id)!;
    const parent = row.parentId && entries.get(row.parentId);
    if (parent) parent.children.push(node);
    else roots.push(node);
  }
  if (exclude) {
    // 选上级时剔除当前节点和全部后代，不能把被剔除的后代重新挂回根层。
    const disabled = new Set(nodes.filter((row) => !row.enabled).map((row) => row.id));
    const available = (items: TreeNode[]): TreeNode[] =>
      items.flatMap((node) => {
        if (node.key === exclude) return [];
        const children = available(node.children);
        return [{ ...node, disabled: disabled.has(node.key), children }];
      });
    return available(roots);
  }
  const search = keyword.trim().toLowerCase();
  function matches(node: TreeNode): boolean {
    node.children = node.children.filter(matches);
    return !!node.children.length || node.title.toLowerCase().includes(search);
  }
  return [
    {
      key: ALL_NODES,
      value: ALL_NODES,
      title: '全部',
      children: search ? roots.filter(matches) : roots,
    },
  ];
}

export function useMasterTree(
  revision: BillVersion | undefined,
  enabled: boolean,
  source?: ReferenceTreeSource,
) {
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const query = useQuery({
    queryKey: billQueryKeys.tree(orgId, revision, source),
    queryFn: ({ signal }) => billApi.tree(revision!, source, signal),
    enabled: enabled && !!revision,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(query);
  return {
    data: error ? undefined : query.data,
    error,
    loading: !error && query.isPending,
    fetching: query.isFetching,
    reload: () => void query.refetch({ cancelRefetch: false }),
  };
}

export function useTreeRange(structure?: MasterDataTree['structure'], nodes?: MasterDataNode[]) {
  const [includeNode, setNode] = useState(true);
  const [includeChildren, setChildren] = useState(true);
  function range(key?: string): TreeRange {
    if (!key || key === ALL_NODES || !structure || structure === 'FLAT') return {};
    return { treeNodeId: key, includeChildren, ...(structure === 'TREE' ? { includeNode } : {}) };
  }
  return {
    range,
    key: [includeNode, includeChildren],
    footer: (key?: string, reset?: () => void) => (
      <Flex vertical gap={4}>
        {structure === 'TREE' && (
          <Checkbox
            checked={includeNode}
            disabled={!key || key === ALL_NODES}
            onChange={(event) => {
              setNode(event.target.checked);
              reset?.();
            }}
          >
            包含本级
          </Checkbox>
        )}
        <Checkbox
          checked={includeChildren}
          disabled={!key || key === ALL_NODES || !nodes?.some((node) => node.parentId === key)}
          onChange={(event) => {
            setChildren(event.target.checked);
            reset?.();
          }}
        >
          包含下级
        </Checkbox>
      </Flex>
    ),
  };
}
