import { useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { appWorkspaceApi } from './api';
import { ALL, groupFilter, UNGROUPED } from './groups';
import type { ObjectKind, WorkspaceKind, WorkspaceResource } from './types';

interface Directory {
  application: string;
  kind: WorkspaceKind;
  group: string;
  objectKind?: ObjectKind;
  selectedId?: string;
}

interface Visit {
  directory: Directory;
  pageNum: number;
  pageSize: number;
  keyword: string;
}

interface BrowserOptions {
  active: boolean;
  scope: readonly unknown[];
  applications: Map<string, string>;
  initialApplication?: string;
  kinds: WorkspaceKind[];
  recentKey: readonly unknown[];
}

export function useWorkspaceBrowser({
  active,
  scope,
  applications,
  initialApplication,
  kinds,
  recentKey,
}: BrowserOptions) {
  const feedback = useOperationFeedback();
  const client = useQueryClient();
  // 工作台实例已按身份、权限和应用目录隔离。只记住本实例里切换前的位置，不持久化资源内容。
  const visits = useRef(new Map<string, Visit>());
  const [groupSearches, setGroupSearches] = useState<Record<string, string>>({});
  const [directory, setDirectory] = useState<Directory>(() => {
    const last = initialApplication ?? client.getQueryData<string>(recentKey);
    return {
      application: last && applications.has(last) ? last : [...applications.keys()][0]!,
      kind: kinds[0]!,
      group: ALL,
    };
  });
  // 关联定位独立于日常浏览，返回时保留原应用、分组、搜索、分页和选中记录。
  const [target, setTarget] = useState<WorkspaceResource>();
  const locating =
    target && applications.has(target.application) && kinds.includes(target.kind)
      ? target
      : undefined;
  const { application, kind } = locating ?? directory;
  const objectKind = locating ? undefined : directory.objectKind;
  const path = [...scope, 'application', application];
  const groupsQuery = useQuery({
    queryKey: [...path, 'groups'],
    queryFn: ({ signal }) => appWorkspaceApi.groups(application, signal),
    enabled: active,
    meta: { errorPresentation: 'local-initial' },
  });
  const groupsError = getBlockingQueryError(groupsQuery);
  const groups = groupsError ? [] : (groupsQuery.data ?? []);
  const ready = active && !!groupsQuery.data && !groupsError;
  const filter = groupFilter(directory.group);
  const deleted =
    ready && !locating && filter.groupId && !groups.some((group) => group.id === filter.groupId);
  const list = useListPageQuery<WorkspaceResource>({
    queryKey: [
      ...scope,
      'application',
      directory.application,
      'list',
      directory.kind,
      directory.group,
      directory.objectKind,
    ],
    queryFn: ({ pageNum, pageSize, keyword }) =>
      appWorkspaceApi.listPage({
        application: directory.application,
        kind: directory.kind,
        objectKind: directory.objectKind,
        ...filter,
        pageNum,
        pageSize,
        keyword,
      }),
    enabled: ready && !locating && !deleted,
  });
  // 从编辑器返回时，资源可能已被他人移组。仅在原行确实离开当前结果时再按主键核对。
  const missing =
    !deleted &&
    directory.selectedId &&
    list.query.isSuccess &&
    !list.query.isFetching &&
    !list.records.some((row) => row.resourceId === directory.selectedId);
  const resourceId = locating?.resourceId ?? (missing ? directory.selectedId : undefined);
  const exact = useQuery({
    queryKey: [...path, 'locate', kind, resourceId],
    queryFn: ({ signal }) =>
      appWorkspaceApi.listPage(
        {
          application,
          kind,
          resourceId: resourceId!,
          pageNum: 1,
          pageSize: list.pageSize,
        },
        signal,
      ),
    enabled: ready && !!resourceId,
    meta: { errorPresentation: 'local-initial' },
  });
  const current = locating ? exact : list.query;
  // 目录已确认分组被删除后，旧成员查询的失败不能挡住“查看全部”入口。
  const error = groupsError ?? (deleted ? null : getBlockingQueryError(current));
  const loading = isInitialQueryPending(groupsQuery, current);
  const page = ready && !deleted && !error ? current.data : undefined;
  const rows = page?.records ?? [];
  const selected = rows.find(
    (row) => row.resourceId === (locating?.resourceId ?? directory.selectedId),
  );
  const locatedGroup = selected ? (selected.groupId ?? UNGROUPED) : ALL;
  const group = locating ? locatedGroup : directory.group;
  const displaced =
    !locating && missing && !exact.isFetching && !getBlockingQueryError(exact)
      ? exact.data?.records[0]
      : undefined;

  function change(next: Partial<Directory>) {
    if (next.application && next.application !== application) {
      visits.current.set(directory.application, {
        directory,
        pageNum: list.pageNum,
        pageSize: list.pageSize,
        keyword: list.keyword,
      });
      const saved = visits.current.get(next.application);
      setDirectory(
        saved?.directory ?? { application: next.application, kind: kinds[0]!, group: ALL },
      );
      list.onSearch(saved?.keyword ?? '');
      list.onPageChange(saved?.pageNum ?? 1, saved?.pageSize ?? list.pageSize);
      client.setQueryData(recentKey, next.application);
    } else {
      setDirectory({
        application,
        kind,
        group,
        objectKind: next.kind ? undefined : objectKind,
        ...next,
      });
      if (locating || next.kind) list.onSearch('');
      else list.resetPage();
    }
    setTarget(undefined);
  }

  async function refresh() {
    await client.invalidateQueries({ queryKey: path });
  }

  async function regrouped(key: string, selectedId?: string) {
    if (locating || key === directory.group) {
      await refresh();
    } else {
      // 删除当前空组后不能再刷新该组列表。仅重取目录，切换分组时由新查询加载成员。
      await client.invalidateQueries({ queryKey: path, refetchType: 'none' });
      await client.refetchQueries({ queryKey: [...path, 'groups'] });
    }
    if (!locating) change({ group: key, selectedId });
  }

  function search(raw: string) {
    const keyword = raw.trim();
    if (keyword.length > 160) {
      feedback.warning('搜索关键词不能超过 160 个字符');
      return;
    }
    setDirectory({ application, kind, group, objectKind });
    setTarget(undefined);
    list.onSearch(keyword);
  }

  return {
    application,
    kind,
    objectKind,
    group,
    groups,
    loading,
    error,
    rows,
    selected,
    displaced,
    deleted,
    locating,
    change,
    search,
    refresh,
    regrouped,
    locate: setTarget,
    groupId: groupFilter(group).groupId,
    pageNum: locating ? 1 : list.pageNum,
    pageSize: list.pageSize,
    total: page?.total ?? 0,
    keyword: locating ? '' : list.keyword,
    groupSearchInput: {
      value: groupSearches[application] ?? '',
      onChange: (value: string) => setGroupSearches({ ...groupSearches, [application]: value }),
    },
    select: (selectedId: string) => {
      if (!locating) setDirectory({ ...directory, selectedId });
    },
    onPageChange: (pageNum: number, pageSize: number) => {
      if (locating) return;
      setDirectory({ ...directory, selectedId: undefined });
      list.onPageChange(pageNum, pageSize);
    },
  };
}

export type WorkspaceBrowser = ReturnType<typeof useWorkspaceBrowser>;
