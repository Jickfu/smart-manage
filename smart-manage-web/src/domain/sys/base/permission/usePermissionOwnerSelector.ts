import { useMemo } from 'react';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { permissionApi } from './api';
import { buildPermissionCatalog, permissionScopeParams, toOwnerOption } from './permissionOwner';
import type { PermissionOwnerVO } from './types';

export function usePermissionOwnerSelector(catalog: readonly PermissionOwnerVO[]) {
  return useMemo(
    () =>
      defineRefSelector<ReturnType<typeof toOwnerOption>>({
        selectorKey: ['sys-permission-owner'],
        mode: 'tree-table',
        modalTitle: '选择权限归属',
        treeData: buildPermissionCatalog(catalog, false),
        fieldNames: { key: 'key', label: 'label' },
        displayRender: (owner) => owner.label,
        fetchFn: async ({ pageNum, pageSize, keyword, parentId }) => {
          const result = await permissionApi.selectOwners({
            pageNum,
            pageSize,
            keyword,
            ...permissionScopeParams(parentId ?? 'all'),
          });
          return { ...result, records: result.records.map(toOwnerOption) };
        },
        columns: [
          { title: '所属应用', dataIndex: 'appName', width: 160 },
          {
            title: '权限归属',
            dataIndex: 'featureName',
            render: (_, owner) => owner.featureName ?? '应用级权限',
          },
          {
            title: '功能标识 / 应用编码',
            dataIndex: 'featureKey',
            width: 240,
            render: (_, owner) => owner.featureKey ?? owner.appNumber,
          },
        ],
      }),
    [catalog],
  );
}
