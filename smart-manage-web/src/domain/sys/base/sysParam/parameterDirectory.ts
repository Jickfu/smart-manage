import { useMemo } from 'react';
import { useQuery } from '@tanstack/react-query';
import { defineRefSelector } from '@/domain/common/page/edit/defineRefSelector';
import { sysParamApi } from './api';
import { sysParamQueryKeys } from './queryKeys';
import type { SysParamDirectoryRow, SysParamFeature } from './types';

interface DirectoryNode extends Record<string, unknown> {
  key: string;
  title: string;
  children: DirectoryNode[];
}

// 查询已按目录排序，顺序加入节点即可同时保留空应用，避免每插入一个功能都复制整组数据。
export function directoryTree(rows: SysParamDirectoryRow[], includeFeatures: boolean) {
  const domains = new Map<string, DirectoryNode>();
  const apps = new Map<string, DirectoryNode>();
  for (const row of rows) {
    let domain = domains.get(row.domainId);
    if (!domain) {
      domain = { key: 'domain:' + row.domainId, title: row.domainName, children: [] };
      domains.set(row.domainId, domain);
    }
    if (!row.appId) continue;
    let app = apps.get(row.appId);
    if (!app) {
      app = { key: 'app:' + row.appId, title: row.appName ?? '', children: [] };
      apps.set(row.appId, app);
      domain.children.push(app);
    }
    if (includeFeatures && row.id) {
      app.children.push({ key: 'feature:' + row.id, title: row.name ?? '', children: [] });
    }
  }
  return [...domains.values()];
}

export function useParameterDirectory(enabled = true) {
  return useQuery({
    queryKey: sysParamQueryKeys.directory(),
    queryFn: sysParamApi.directory,
    staleTime: 5 * 60 * 1000,
    meta: { errorPresentation: 'local-initial' },
    enabled,
  });
}

/** 参数维护者只需要功能路径和标识，引用选择不要求具备应用管理、功能管理权限。 */
export function useParameterFeatureRefSelector(rows?: SysParamDirectoryRow[]) {
  return useMemo(
    () =>
      defineRefSelector<SysParamFeature>({
        selectorKey: ['sys-param-feature'],
        mode: 'tree-table',
        modalTitle: '选择功能',
        treeData: [{ key: 'root', title: '全部功能', children: directoryTree(rows ?? [], false) }],
        fetchFn: ({ pageNum, pageSize, keyword, parentId }) => {
          const [scope, id] = parentId?.split(':') ?? [];
          return sysParamApi.featurePage({
            pageNum,
            pageSize,
            keyword,
            appId: scope === 'app' ? id : undefined,
            domainId: scope === 'domain' ? id : undefined,
          });
        },
        displayRender: (record) => record.name,
        fieldNames: { key: 'id', label: 'name' },
        columns: [
          { title: '功能标识', dataIndex: 'featureKey', width: 220 },
          { title: '名称', dataIndex: 'name' },
          { title: '应用', dataIndex: 'appName', width: 140 },
        ],
      }),
    [rows],
  );
}
