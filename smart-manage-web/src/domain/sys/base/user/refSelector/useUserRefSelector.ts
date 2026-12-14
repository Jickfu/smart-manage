import { createElement, useMemo, useState } from 'react';
import { Checkbox } from 'antd';
import type { RefSelectorFieldConfig } from '@/domain/common/page/edit/EditPage';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { orgApi } from '@/domain/sys/base/org/api';
import { orgQueryKeys } from '@/domain/sys/base/org/queryKeys';
import type { OrgTreeNode } from '@/domain/sys/base/org/types';
import { userApi } from '../api';
import type { UserListVO } from '../types';
import { UNASSIGNED_KEY, userOrgScope } from '../userOrgScope';

const toTreeNode = (node: OrgTreeNode): { key: string; title: string; children: unknown[] } => ({
  key: node.id,
  title: node.name,
  children: node.children.map(toTreeNode),
});

/** 用户引用选择器；提交稳定用户引用，敏感联系方式由具体业务在服务端解析。 */
export function useUserRefSelector(options?: {
  multiple?: boolean;
  title?: string;
  /** 收件人允许无任职用户，代理用户等场景仍按真实组织选择。 */
  includeUnassigned?: boolean;
}): RefSelectorFieldConfig {
  const [includeDescendants, setIncludeDescendants] = useState(true);
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.tree(false),
    queryFn: () => orgApi.tree(false),
    staleTime: 5 * 60 * 1000,
  });
  const { isPending, refetch } = treeQuery;
  const treeError = getBlockingQueryError(treeQuery);
  const multiple = options?.multiple ?? false;
  const title = options?.title ?? '选择用户';
  const includeUnassigned = options?.includeUnassigned ?? false;
  const treeData = useMemo(() => {
    if (!treeQuery.data) return [];
    const nodes = treeQuery.data.map(toTreeNode);
    if (includeUnassigned) nodes.push({ key: UNASSIGNED_KEY, title: '未分配部门', children: [] });
    return nodes;
  }, [includeUnassigned, treeQuery.data]);
  return useMemo(
    () =>
      defineRefSelector<UserListVO>({
        selectorKey: ['sys-base-user', multiple, includeUnassigned, includeDescendants],
        mode: multiple ? 'tree-table-multiple' : 'tree-table',
        modalTitle: title,
        fetchFn: async ({ parentId, ...params }) => {
          if (!parentId) return { records: [], total: 0 };
          return userApi.listPage({ ...params, ...userOrgScope(parentId, includeDescendants) });
        },
        displayRender: (record) => record.name,
        fieldNames: { key: 'id', label: 'name' },
        treeData,
        treeState: { loading: isPending, error: treeError, onRetry: refetch },
        defaultTreeKey: treeData[0]?.key,
        treeFooter: (selectedKey) =>
          createElement(
            Checkbox,
            {
              disabled: selectedKey === UNASSIGNED_KEY,
              checked: selectedKey !== UNASSIGNED_KEY && includeDescendants,
              onChange: (event) => setIncludeDescendants(event.target.checked),
            },
            '包含下级',
          ),
        columns: [
          { title: '工号', dataIndex: 'number', width: 140 },
          { title: '姓名', dataIndex: 'name', width: 160 },
          { title: '用户名', dataIndex: 'username' },
        ],
      }),
    [
      includeDescendants,
      includeUnassigned,
      multiple,
      title,
      treeData,
      isPending,
      treeError,
      refetch,
    ],
  );
}
