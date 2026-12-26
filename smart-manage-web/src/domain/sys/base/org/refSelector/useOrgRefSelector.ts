import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import type { RefSelectorFieldConfig } from '@/domain/common/page/edit/EditPage';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { orgApi } from '../api';
import { orgQueryKeys } from '../queryKeys';
import type { OrgListVO, OrgTreeNode, OrgType } from '../types';

export interface OrgRefRecord {
  id: string;
  number: string;
  name: string;
  namePath?: string;
  orgType?: OrgType;
}

const ORG_TYPE_LABELS: Record<OrgType, string> = {
  GROUP: '集团',
  COMPANY: '公司',
  DEPARTMENT: '部门',
};

const toSelectableTreeNode = (
  node: OrgTreeNode,
  excludedId: string | undefined,
  childType: OrgType,
): Record<string, unknown> | null => {
  // 当前组织、其全部后代和已封存分支都不能成为新的上级组织。
  if (node.id === excludedId || node.archived || childType === 'GROUP') return null;
  // 部门的下级也只能是部门，整支均不可作为公司的上级。
  if (childType === 'COMPANY' && node.orgType === 'DEPARTMENT') return null;
  return {
    key: node.id,
    title: node.name,
    children: node.children
      .map((child) => toSelectableTreeNode(child, excludedId, childType))
      .filter((child): child is Record<string, unknown> => child !== null),
  };
};

/** 组织引用选择器：左侧行政组织树，右侧展示当前节点及其直接下级。 */
export function useOrgRefSelector(
  excludedId: string | undefined,
  enabled: boolean,
  childType: OrgType,
): RefSelectorFieldConfig {
  const treeQuery = useQuery({
    meta: { errorPresentation: 'local-initial' },
    queryKey: orgQueryKeys.tree(),
    queryFn: () => orgApi.tree(false),
    staleTime: 5 * 60 * 1000,
    enabled: enabled && childType !== 'GROUP',
  });
  const { isPending, refetch } = treeQuery;
  const treeError = getBlockingQueryError(treeQuery);
  const treeData = useMemo(
    () =>
      (treeQuery.data ?? [])
        .map((node) => toSelectableTreeNode(node, excludedId, childType))
        .filter((node): node is Record<string, unknown> => node !== null),
    [childType, excludedId, treeQuery.data],
  );

  return useMemo(
    () =>
      defineRefSelector<OrgListVO>({
        selectorKey: ['sys-base-org-parent', excludedId ?? 'new', childType],
        mode: 'tree-table',
        modalTitle: '选择上级组织',
        fetchFn: (params) =>
          orgApi.parentListPage({
            pageNum: params.pageNum,
            pageSize: params.pageSize,
            keyword: params.keyword,
            parentId: params.parentId,
            excludedId,
            childType,
          }),
        displayRender: (record) => record.name,
        fieldNames: { key: 'id', label: 'name' },
        treeData,
        treeState: { loading: isPending, error: treeError, onRetry: refetch },
        columns: [
          { title: '编码', dataIndex: 'number', width: 160 },
          { title: '名称', dataIndex: 'name', width: 180 },
          { title: '长名称', dataIndex: 'namePath' },
          {
            title: '组织类型',
            dataIndex: 'orgType',
            width: 100,
            render: (value) => ORG_TYPE_LABELS[value as OrgType],
          },
        ],
      }),
    [childType, excludedId, treeData, isPending, treeError, refetch],
  );
}
