import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { appWorkspaceApi } from '../appWorkspace/api';
import { ALL, groupFilter } from '../appWorkspace/groups';
import type { WorkspaceKind, WorkspaceResource } from '../appWorkspace/types';
import {
  memberKey,
  memberLimit,
  memberSelection,
  selectedResources,
  type Resource,
} from './members';
import type { Omission } from './memberScope';
import { appSolutionKeys } from './queryKeys';

type Context = Record<string, string>;
const categories: WorkspaceKind[] = ['BILL', 'RULE', 'REPORT', 'FLOW'];

export async function inventory(
  application: string,
  group: string,
  kinds: string,
  signal: AbortSignal,
) {
  const visible = categories.filter((kind) => kinds.split(',').includes(kind));
  const lists = await Promise.all(
    visible.map(async (kind) => {
      const rows: WorkspaceResource[] = [];
      let pageNum = 1;
      for (;;) {
        const page = await appWorkspaceApi.listPage(
          {
            application,
            kind,
            ...groupFilter(group),
            pageNum,
            pageSize: 100,
          },
          signal,
        );
        rows.push(...page.records);
        if (!page.records.length || rows.length >= page.total) return rows;
        pageNum++;
      }
    }),
  );
  return lists.flat();
}

function exclusionReason(row: WorkspaceResource) {
  if (row.status === 'DRAFT') return '只有草稿，请在来源发布后再选';
  if (row.status === 'CODE') return '代码模块提供，程序不随包交付';
  return '不在当前应用可交付目录内，请核对来源和依赖';
}

/** 发布目录按正式版列出。工作台另含纯草稿、代码对象及不可交付的资源。 */
export function workspaceExclusions(rows: WorkspaceResource[], available: Set<string>) {
  const excluded: Omission[] = [];
  const seen = new Set(available);
  for (const row of rows) {
    const identity = row.kind + ':' + row.number;
    if (row.kind === 'SOLUTION' || seen.has(identity)) continue;
    seen.add(identity);
    excluded.push({
      name: row.name,
      key: row.number,
      kind: row.kind,
      objectKind: row.objectKind,
      reason: exclusionReason(row),
    });
  }
  return excluded;
}

export function compositionStart(
  context: Context,
  options: Resource[],
  inventory: WorkspaceResource[],
) {
  const group = context.composeMode === 'group';
  const single = context.composeMode === 'resource';
  const keys = new Set(
    inventory
      .filter((row) => row.status === 'PUBLISHED' || row.status === 'CHANGED')
      .map((row) => row.kind + ':' + row.number),
  );
  const source = options.filter((item) =>
    single
      ? memberKey(item) === context.composeKind + ':' + context.composeKey
      : !group || keys.has(memberKey(item)),
  );
  const seen = new Set<string>();
  const ambiguous = new Set<string>();
  for (const item of source) {
    if (item.kind !== 'FLOW' || item.managedElsewhere) continue;
    if (seen.has(item.key)) ambiguous.add(item.key);
    seen.add(item.key);
  }
  const disabled = new Set(
    options
      .filter((item) => item.kind === 'BILL' && item.workflowEnabled === false)
      .map((item) => item.key),
  );
  const selected = source.filter(
    (item) =>
      !item.managedElsewhere &&
      (item.kind !== 'FLOW' || (!ambiguous.has(item.key) && !disabled.has(item.source ?? ''))),
  );
  const members = memberSelection(selected, options);
  const size = selectedResources(options, members).length;
  const available = new Set(options.map(memberKey));
  const excluded = workspaceExclusions(inventory, available);
  let label = '当前应用';
  if (single) label = '所选资源「' + context.composeName + '」';
  if (group) label = '分组「' + context.composeGroupName + '」';
  const notes = [
    source.some((item) => item.managedElsewhere)
      ? '预选范围含其他方案管理的资源，请核对是否有必选依赖被占用。'
      : '',
    !source.length ? '未找到可预选的正式版，请核对范围或手工选择成员。' : '',
    ambiguous.size
      ? '流程 ' + [...ambiguous].join('、') + ' 有多个发布版，未自动加入，请在选择成员时指定版本。'
      : '',
    size > memberLimit
      ? '范围含依赖共 ' + size + ' 项，超过上限，未自动加入。请缩小范围或手工选择。'
      : '',
  ];
  return {
    members: size > memberLimit ? undefined : members,
    notice: '预选范围为' + label + '。' + notes.join(''),
    excluded,
  };
}

export function useComposition(context: Context | undefined, options: Resource[], ready: boolean) {
  const mode = context?.composeMode;
  const application = context?.application;
  const group = mode === 'group' ? context?.composeGroup : ALL;
  const kinds = context?.composeKinds ?? '';
  const [start, setStart] = useState<ReturnType<typeof compositionStart>>();
  const enabled = !!(
    application &&
    group &&
    ready &&
    !start &&
    (mode === 'application' || mode === 'group')
  );
  const query = useQuery({
    queryKey: [
      ...appSolutionKeys.catalog(),
      'composition',
      application,
      group,
      kinds,
      context?.revision,
    ],
    queryFn: ({ signal }) => inventory(application!, group!, kinds, signal),
    enabled: enabled && !!kinds,
    gcTime: 0,
    meta: { errorPresentation: 'local-initial' },
  });
  // 预选只消费一次。目录刷新和分组变更不应替换用户已核对的成员。
  if (
    context &&
    application &&
    ready &&
    !start &&
    (mode === 'resource' || (enabled && ((query.isSuccess && !query.isFetching) || !kinds)))
  ) {
    setStart(compositionStart(context, options, query.data ?? []));
  }
  return {
    start: context ? start : undefined,
    error: enabled ? getBlockingQueryError(query) : null,
    loading: enabled && (isInitialQueryPending(query) || query.isFetching),
    retry: () => {
      if (enabled && kinds) void query.refetch();
    },
  };
}
