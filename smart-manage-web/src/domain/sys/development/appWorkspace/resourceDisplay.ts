import type { WorkspaceResource } from './types';

export const statusLabels = {
  DRAFT: '草稿',
  PUBLISHED: '已发布',
  CHANGED: '有未发布修改',
  CODE: '只读',
};

export const statusColors = {
  DRAFT: 'default',
  PUBLISHED: 'success',
  CHANGED: 'warning',
  CODE: 'default',
};

export function binding(key?: string, version?: number) {
  return key && version ? key + ' · V' + version : key;
}

export function displayVersion(row: WorkspaceResource) {
  if (!row.publishedVersion) return '未发布';
  return row.kind === 'SOLUTION' ? row.publishedVersion : 'V' + row.publishedVersion;
}
