// @vitest-environment jsdom
import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { expect, it } from 'vitest';
import { billDesignKeys } from '@/domain/sys/development/billDesign/queryKeys';
import { appSolutionKeys } from '@/domain/sys/development/appSolution/queryKeys';
import { workspaceRoot } from '@/domain/sys/development/appWorkspace/queryKeys';
import { executionQueryKeys } from '@/domain/sys/scheduler/execution/queryKeys';
import { jobQueryKeys } from '@/domain/sys/scheduler/job/queryKeys';
import { basicDataQueryKeys } from '../basicData/queryKeys';
import { domainQueryKeys } from '../domain/queryKeys';
import { menuQueryKeys } from '../menu/queryKeys';
import { menuMutationKeys } from '../menu/menuMutationKeys';
import { numberRuleQueryKeys } from '../numberRule/queryKeys';
import { roleQueryKeys } from '../role/queryKeys';
import { sysParamQueryKeys } from '../sysParam/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';
import {
  appEnabledKeys,
  appSaveKeys,
  appSaveKeysForDomain,
  domainEnabledKeys,
  domainSaveKeys,
  refreshAppQueries,
} from './appMutationKeys';
import { appQueryKeys } from './queryKeys';

it('应用复制使用的可选领域随保存与启停刷新', async () => {
  const client = new QueryClient();
  const key = ['ref-selector', domainQueryKeys.enabledSelector, 1];
  try {
    for (const keys of [domainSaveKeys, domainEnabledKeys]) {
      client.setQueryData(key, ['demo']);
      await refreshAppQueries(client, keys);
      expect(client.getQueryState(key)?.isInvalidated).toBe(true);
    }
  } finally {
    client.clear();
  }
});

it('应用改属只刷新原、新领域汇总，按应用和任务查询的执行快照不变', async () => {
  const client = new QueryClient();
  const affected = ['1', '2'].map((domainId) => executionQueryKeys.list({ domainId }));
  const unaffected = [
    executionQueryKeys.list({}),
    executionQueryKeys.list({ domainId: '3' }),
    executionQueryKeys.list({ domainId: '1', appId: '4' }),
    executionQueryKeys.list({ jobId: '5' }),
  ];
  try {
    for (const key of [...affected, ...unaffected]) client.setQueryData(key, []);
    await refreshAppQueries(client, appSaveKeysForDomain('1', '1'));
    for (const key of affected) expect(client.getQueryState(key)?.isInvalidated).toBe(false);
    await refreshAppQueries(client, appSaveKeysForDomain('1', '2'));
    for (const key of affected) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
    for (const key of unaffected) expect(client.getQueryState(key)?.isInvalidated).toBe(false);
  } finally {
    client.clear();
  }
});

it.each([
  ['应用', appSaveKeys],
  ['领域', domainSaveKeys],
] as const)('%s保存同步关联目录并保留执行快照和无关数据', async (source, keys) => {
  const client = new QueryClient();
  const shared = [
    [...workspaceRoot, 'actor', 'org', 'catalog'],
    billDesignKeys.catalog(),
    numberRuleQueryKeys.references(),
    numberRuleQueryKeys.list({ domainId: '1' }),
    sysParamQueryKeys.directory(),
    jobQueryKeys.catalog(),
    executionQueryKeys.catalog(),
    ['ref-selector', ['sys-param-feature'], 1],
  ];
  const app = [
    appSolutionKeys.detail('3'),
    sysParamQueryKeys.list({ appId: '2' }),
    jobQueryKeys.list({ domainId: '1', appId: '2' }),
    jobQueryKeys.detail('3'),
    jobQueryKeys.classes(),
    ['authorization-query', 'usage', '4'],
  ];
  const domain = [basicDataQueryKeys.tree(), basicDataQueryKeys.category('5')];
  const untouched = [
    billDesignKeys.list(),
    billDesignKeys.detail('demo.office.travel'),
    ['authorization-query', 'members', { roleId: '6' }],
    executionQueryKeys.list({ jobId: '3' }),
    executionQueryKeys.detail('7', '2026-01-01 08:00:00.000000'),
    jobQueryKeys.cronPreview('0 0 3 * * ?'),
    basicDataQueryKeys.list({ categoryId: '5' }),
    sysParamQueryKeys.detail('8'),
    numberRuleQueryKeys.usage('9'),
  ];
  try {
    for (const key of [...shared, ...app, ...domain, ...untouched]) client.setQueryData(key, []);
    await refreshAppQueries(client, keys);
    const invalidated = (key: readonly unknown[]) => client.getQueryState(key)?.isInvalidated;
    for (const key of shared) expect(invalidated(key)).toBe(true);
    for (const key of app) expect(invalidated(key)).toBe(source === '应用');
    for (const key of domain) expect(invalidated(key)).toBe(source === '领域');
    for (const key of untouched) expect(invalidated(key)).toBe(false);
  } finally {
    client.clear();
  }
});

it('已应用的菜单参与方案发布，刷新详情中的目录快照但不影响执行记录', async () => {
  const client = new QueryClient();
  const detail = appSolutionKeys.detail('3');
  const history = appSolutionKeys.view('history');
  try {
    for (const key of [detail, history]) client.setQueryData(key, {});
    await refreshAppQueries(client, menuMutationKeys());
    expect(client.getQueryState(detail)?.isInvalidated).toBe(true);
    expect(client.getQueryState(history)?.isInvalidated).toBe(false);
  } finally {
    client.clear();
  }
});

it.each([
  ['应用', appEnabledKeys],
  ['领域', domainEnabledKeys],
] as const)('%s启停后同步保活菜单和快捷入口，其他应用仍可访问', async (_, keys) => {
  const client = new QueryClient();
  let enabled = true;
  const visibleApps = () => (enabled ? ['base', 'monitor'] : ['base']);
  const monitorItems = () => (enabled ? ['monitor'] : []);
  const observe = (queryKey: readonly unknown[], load: () => string[]) =>
    new QueryObserver(client, { queryKey, queryFn: async () => load(), staleTime: Infinity });
  const observers = [
    observe(appQueryKeys.domainApps(), visibleApps),
    observe(roleQueryKeys.dataScopeWorkspace('9'), visibleApps),
    observe(['authorization-query', 'user', '8'], visibleApps),
    observe(billDesignKeys.catalog(), visibleApps),
    observe(quickLaunchQueryKeys.list({ scope: 'SYSTEM' }), visibleApps),
    observe(menuQueryKeys.userByApp('monitor'), monitorItems),
    observe(
      quickLaunchQueryKeys.list({ scope: 'APPLICATION', appNumber: 'monitor' }),
      monitorItems,
    ),
  ];
  const unsubscribe = observers.map((observer) => observer.subscribe(() => {}));
  try {
    await Promise.all(observers.map((observer) => observer.refetch()));
    for (const nextEnabled of [false, true]) {
      enabled = nextEnabled;
      await refreshAppQueries(client, keys);
      expect(observers.map((observer) => observer.getCurrentResult().data)).toEqual([
        visibleApps(),
        visibleApps(),
        visibleApps(),
        visibleApps(),
        visibleApps(),
        monitorItems(),
        monitorItems(),
      ]);
    }
  } finally {
    unsubscribe.forEach((dispose) => dispose());
    client.clear();
  }
});

it('启停时不复用提交前尚未返回的菜单首查', async () => {
  const client = new QueryClient();
  let resolveFirst!: (items: string[]) => void;
  const first = new Promise<string[]>((resolve) => {
    resolveFirst = resolve;
  });
  let requestCount = 0;
  const menu = new QueryObserver(client, {
    queryKey: menuQueryKeys.userByApp('monitor'),
    queryFn: async () => (++requestCount === 1 ? first : []),
  });
  const unsubscribe = menu.subscribe(() => {});
  try {
    await refreshAppQueries(client, appEnabledKeys);
    resolveFirst(['monitor']);
    await first;
    expect(menu.getCurrentResult().data).toEqual([]);
  } finally {
    unsubscribe();
    client.clear();
  }
});
