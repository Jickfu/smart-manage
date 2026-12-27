// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { domainApi } from '../domain/api';
import { numberRuleQueryKeys } from '../numberRule/queryKeys';
import { basicDataApi } from './api';
import { basicDataAccess } from './permissions';
import { basicDataQueryKeys } from './queryKeys';
import { useBasicDataRefSelector } from './refSelector';
import type { BasicDataCategory, BasicDataDomainNode, BasicDataListVO } from './types';
import BasicDataListPage from './BasicDataListPage';
import BasicDataEditPage from './BasicDataEditPage';

vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm:
    () =>
    async ({ onConfirm }: { onConfirm: () => Promise<void> }) =>
      onConfirm(),
}));

const props = {
  appNumber: 'base',
  componentKey: 'sys/base/basic-data',
  tabKey: 'base-list',
  title: '基础资料',
  active: true,
};
const permissions = basicDataAccess.permissions;
const category: BasicDataCategory = {
  id: '2',
  number: 'COLOR',
  name: '颜色',
  domainId: '1',
  domainName: '系统管理',
  enabled: true,
  systemPreset: false,
  numberRuleKey: 'test',
  numberRuleName: '手工旧规则',
  numberRuleEnabled: false,
  numberMode: 'MANUAL',
  version: 3,
};
const domain: BasicDataDomainNode = {
  type: 'domain',
  key: 'domain:1',
  id: '1',
  name: '系统管理',
  enabled: true,
  children: [
    { ...category, type: 'category', key: 'category:2' },
    { ...category, type: 'category', key: 'category:3', id: '3', number: 'SIZE', name: '尺码' },
  ],
};
const item: BasicDataListVO = {
  id: '10',
  number: 'RED',
  name: '红色',
  enabled: true,
  version: 7,
  systemPreset: false,
  level: 1,
  isLeaf: true,
  sort: 0,
  numberPath: 'RED',
  namePath: '红色',
  categoryId: '2',
  categoryName: '颜色',
};
const list = (categoryId = '2', revision = '1') => (
  <BasicDataListPage {...props} context={{ categoryId, revision }} />
);
let root: Root;
let container: HTMLDivElement;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(basicDataQueryKeys.tree(), [domain]);
  client.setQueryData(basicDataQueryKeys.category('2'), category);
  vi.spyOn(basicDataApi, 'categoryTree').mockResolvedValue([domain]);
  vi.spyOn(basicDataApi, 'categoryDetail').mockResolvedValue(category);
  vi.spyOn(basicDataApi, 'numberRuleOptions').mockResolvedValue([]);
  vi.spyOn(basicDataApi, 'listPage').mockImplementation(async ({ categoryId }) => ({
    records: categoryId === '2' ? [item] : [],
    total: categoryId === '2' ? 1 : 0,
    pageNum: 1,
    pageSize: 20,
  }));
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function render(page: ReactNode, grants: string[] = ['*']) {
  client.setQueryData(['current-user-permissions', basicDataAccess.prefix], grants);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {page}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await settle();
}
const settle = () =>
  act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
const button = (label: string, scope: ParentNode = container) =>
  [...scope.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
const actions = () => container.querySelector('[aria-label="分类管理"]')!;
const click = async (element: HTMLElement) => {
  await act(async () => element.click());
  await settle();
};
const typeText = (input: HTMLInputElement, value: string) =>
  act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });

it('定位指定分类，搜索隐藏所选分类时清空列表和命令，再次定位重置搜索', async () => {
  await render(list());
  expect(container.textContent).toContain('红色');
  await click(container.querySelector<HTMLInputElement>('thead input[type=checkbox]')!);
  expect(container.textContent).toContain('已选 1 条');
  const input = container.querySelector<HTMLInputElement>(
    'input[placeholder="搜索分类编码或名称"]',
  )!;
  await typeText(input, 'SIZE');
  expect(container.textContent).toContain('尺码');
  expect(container.textContent).not.toContain('红色');
  expect(container.textContent).not.toContain('已选 1 条');
  expect(button('编辑', actions())!.disabled).toBe(true);
  await typeText(input, '');
  expect(container.textContent).not.toContain('红色');
  await render(list('2', '2'));
  expect(container.textContent).toContain('红色');
});

it('分类维护只使用本模块权限，锁定编码、保留已停用规则，保存时不提交启停并同步引用', async () => {
  const save = vi.spyOn(basicDataApi, 'saveCategory').mockResolvedValue('2');
  const select = vi.spyOn(domainApi, 'select');
  const listKey = numberRuleQueryKeys.list({});
  const usageKey = numberRuleQueryKeys.usage('99');
  client.setQueryData(listKey, []);
  client.setQueryData(usageKey, {});
  await render(list(), [permissions.list, permissions.detail, permissions.save]);
  await click(button('编辑', actions())!);
  const modal = document.querySelector('[role=dialog]')!;
  expect(select).not.toHaveBeenCalled();
  expect(modal.textContent).toContain('系统管理');
  const numberInput = modal.querySelector<HTMLInputElement>('input[id$="_number"]')!;
  expect(numberInput.value).toBe('COLOR');
  expect(numberInput.disabled).toBe(true);
  expect(modal.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input')!.value).toBe(
    '手工旧规则（已停用）',
  );
  await click(button('保存', modal)!);
  expect(save).toHaveBeenCalledWith(
    expect.objectContaining({ id: '2', number: 'COLOR', version: 3, numberRuleKey: 'test' }),
  );
  expect(save.mock.calls[0]![0]).not.toHaveProperty('enabled');
  expect(client.getQueryState(listKey)?.isInvalidated).toBe(true);
  expect(client.getQueryState(usageKey)?.isInvalidated).toBe(true);
});

it('分类和资料启停以及分类删除均使用列表快照版本，不额外读取详情', async () => {
  const toggleCategory = vi.spyOn(basicDataApi, 'setCategoryEnabled').mockResolvedValue('');
  const toggleItems = vi.spyOn(basicDataApi, 'setEnabled').mockResolvedValue('');
  const remove = vi.spyOn(basicDataApi, 'deleteCategory').mockResolvedValue('');
  await render(list(), [permissions.list, permissions.disable, permissions.delete]);
  expect(button('RED')).toBeUndefined();
  await click(button('禁用', actions())!);
  expect(toggleCategory).toHaveBeenCalledWith({ id: '2', version: 3 }, false);
  await click(container.querySelector<HTMLInputElement>('thead input[type=checkbox]')!);
  await click(button('禁用')!);
  expect(toggleItems).toHaveBeenCalledWith([{ id: '10', version: 7 }], false);
  await click(button('删除', actions())!);
  expect(remove).toHaveBeenCalledWith('2', 3);
  expect(basicDataApi.categoryDetail).not.toHaveBeenCalled();
});

it('仅详情权限只读打开资料和分类，不加载规则候选', async () => {
  const open = vi.spyOn(useWorkbenchStore.getState(), 'openBillTab').mockReturnValue('opened');
  await render(list(), [permissions.list, permissions.detail]);
  await click(button('RED')!);
  expect(open).toHaveBeenCalledWith('base', expect.any(String), '10', OperationType.VIEW);
  await click(button('查看', actions())!);
  expect(basicDataApi.numberRuleOptions).not.toHaveBeenCalled();
  expect(button('保存', document)).toBeUndefined();
});

it('仅保存权限可以新增节点，使用新增上下文，成功后关闭临时页签', async () => {
  const create = vi.spyOn(basicDataApi, 'createNewData').mockResolvedValue({
    id: '2',
    number: 'COLOR',
    name: '颜色',
    numberMode: 'AUTO_LOCKED',
  });
  const save = vi.spyOn(basicDataApi, 'save').mockResolvedValue('10');
  const exit = vi.spyOn(useWorkbenchStore.getState(), 'removeContentTab').mockResolvedValue();
  await render(
    <BasicDataEditPage
      {...props}
      operationType={OperationType.ADDNEW}
      context={{ categoryId: '2' }}
    />,
    [permissions.save],
  );
  expect(create).toHaveBeenCalledWith('2');
  expect(basicDataApi.categoryDetail).not.toHaveBeenCalled();
  await typeText(container.querySelector<HTMLInputElement>('input[id$="_name"]')!, '蓝色');
  await click(button('保存')!);
  expect(save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '蓝色', categoryId: '2', number: undefined }),
  );
  expect(exit).toHaveBeenCalledWith('base', props.tabKey);
});

it('锁定编码不随编辑保存，回显完整上级路径，不预取上级候选', async () => {
  const parents = vi.spyOn(basicDataApi, 'parentOptions');
  const save = vi.spyOn(basicDataApi, 'save').mockResolvedValue('10');
  const locked = { ...category, numberMode: 'AUTO_LOCKED' as const };
  client.setQueryData(basicDataQueryKeys.category('2'), locked);
  const detail = {
    ...item,
    category: locked,
    parent: { id: '8', name: '颜色', number: 'COL', namePath: '分类/颜色', isLeaf: false },
  };
  client.setQueryData(basicDataQueryKeys.detail('10'), detail);
  vi.spyOn(basicDataApi, 'detail').mockResolvedValue(detail);
  await render(<BasicDataEditPage {...props} billId="10" operationType={OperationType.EDIT} />);
  expect([...container.querySelectorAll('input')].map((input) => input.value)).toContain(
    '分类/颜色',
  );
  expect(parents).not.toHaveBeenCalled();
  await click(button('保存')!);
  expect(save).toHaveBeenCalledWith(
    expect.objectContaining({ id: '10', version: 7, parentId: '8', number: undefined }),
  );
});

it('上级选择按需共享候选，搜索不离开所选分支，资料变化后重新查询', async () => {
  const parents = vi.spyOn(basicDataApi, 'parentOptions').mockResolvedValue([
    { id: '1', number: 'C', name: '颜色', namePath: '颜色', isLeaf: false },
    { id: '2', number: 'A', name: '红色', namePath: '颜色/红色', isLeaf: true, parentId: '1' },
    { id: '3', number: 'B', name: '红色', namePath: '红色', isLeaf: true },
  ]);
  let selector: ReturnType<typeof useBasicDataRefSelector>;
  function Harness() {
    selector = useBasicDataRefSelector(category, '10');
    return null;
  }
  await render(<Harness />);
  expect(parents).not.toHaveBeenCalled();
  const page = { pageNum: 1, pageSize: 10 };
  await act(async () => {
    await selector.fetchFn(page);
    const filtered = await selector.fetchFn({ ...page, keyword: '红色', parentId: '1' });
    expect(filtered.records.map((record) => record.id)).toEqual(['2']);
    expect(parents).toHaveBeenCalledOnce();
    await client.invalidateQueries({ queryKey: basicDataQueryKeys.all });
    await selector.fetchFn(page);
    expect(parents).toHaveBeenCalledTimes(2);
  });
});
