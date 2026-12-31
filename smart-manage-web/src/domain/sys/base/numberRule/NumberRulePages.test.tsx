// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { OperationConfirmOptions } from '@/domain/common/component/operationConfirmTypes';
import { OperationType } from '@/domain/common/page/types';
import { registerPageRegistrationModules } from '@/domain/common/registry/componentRegistry';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import basicDataPages from '../basicData/pageRegistration';
import { basicDataAccess } from '../basicData/permissions';
import { menuQueryKeys } from '../menu/queryKeys';
import { numberRuleApi } from './api';
import { numberRuleAccess } from './permissions';
import { basicDataReferenceKey, type NumberReference, type NumberRuleVO } from './types';
import NumberRuleListPage from './NumberRuleListPage';
import NumberRuleEditPage from './NumberRuleEditPage';
import numberRulePages from './pageRegistration';
import { formatBudget, formatError, normalizeSegments } from './numberFormat';

const confirmOperation = vi.hoisted(() =>
  vi.fn(async (options: OperationConfirmOptions) => {
    await options.onConfirm?.();
    return true;
  }),
);
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => confirmOperation,
}));
registerPageRegistrationModules([basicDataPages, numberRulePages]);

const reference: NumberReference = {
  domainId: '10',
  domainName: '系统',
  appId: '31',
  appName: '系统管理',
  featureId: '41',
  featureName: '基础资料',
  featureKey: 'sys/base/basic-data',
  referenceKey: basicDataReferenceKey,
  name: '节点编号',
  allowedScopes: ['CATEGORY'],
  variables: [
    { key: 'category.number', name: '分类编码', segmentType: 'VARIABLE' },
    { key: 'system.date', name: '系统日期', segmentType: 'DATE' },
  ],
};
const rule: NumberRuleVO = {
  ...reference,
  id: '91',
  version: 3,
  referenceVersion: 7,
  referenceName: reference.name,
  ruleKey: 'custom',
  name: '示例规则',
  scopeType: 'CATEGORY',
  pattern: 'BD-{seq:4}',
  resetPeriod: 'NEVER',
  startValue: 1,
  usageCount: '2',
  enabled: true,
  defaultRule: false,
  hasCounter: true,
  systemPreset: false,
  managed: false,
  segments: [
    { sort: 1, segmentType: 'FIXED', value: 'BD', separator: '-' },
    { sort: 2, segmentType: 'SEQUENCE', length: 4, separator: '' },
  ],
};
const props = {
  appNumber: 'base',
  componentKey: 'sys/base/number-rule',
  active: true,
  tabKey: 'rule',
  title: '编号规则',
};
const listPage = <NumberRuleListPage {...props} />;
const editPage = (
  <NumberRuleEditPage
    {...props}
    componentKey="sys/base/number-rule/edit"
    billId={rule.id}
    operationType={OperationType.EDIT}
  />
);
let client: QueryClient;
let container: HTMLDivElement;
let root: Root;
beforeEach(() => {
  vi.useFakeTimers();
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', basicDataAccess.prefix], []);
  confirmOperation.mockClear();
  vi.spyOn(numberRuleApi, 'listPage').mockResolvedValue({
    records: [rule],
    pageNum: 1,
    pageSize: 20,
    total: 1,
  });
  vi.spyOn(numberRuleApi, 'references').mockResolvedValue([reference]);
  vi.spyOn(numberRuleApi, 'detail').mockResolvedValue(rule);
  vi.spyOn(numberRuleApi, 'save').mockResolvedValue(rule.id);
  vi.spyOn(numberRuleApi, 'setEnabled').mockResolvedValue('');
  vi.spyOn(numberRuleApi, 'setDefault').mockResolvedValue('');
  vi.spyOn(numberRuleApi, 'preview').mockResolvedValue('BD-0001');
  vi.spyOn(numberRuleApi, 'usage').mockResolvedValue({
    defaultRule: false,
    referenceName: reference.name,
    managed: false,
    automaticCount: 1,
    manualCount: 1,
    hasCounter: true,
    categoriesVisible: true,
    categories: [
      { id: '51', number: 'EQUIP', name: '设备', enabled: true, numberMode: 'AUTO_LOCKED' },
      { id: '52', number: 'ORGTYPE', name: '组织类型', enabled: false, numberMode: 'MANUAL' },
    ],
  });
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
  container.remove();
  useWorkbenchStore.setState(useWorkbenchStore.getInitialState(), true);
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});
async function update(action: () => void) {
  await act(async () => action());
  await act(async () => vi.advanceTimersByTimeAsync(50));
}
async function render(page: ReactNode, permissions: string[] = ['*']) {
  client.setQueryData(['current-user-permissions', numberRuleAccess.prefix], permissions);
  await update(() =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {page}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
}
function button(text: string) {
  return [...document.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === text,
  );
}
const click = (text: string) => update(() => button(text)!.click());
function editPrefix(value: string) {
  const input = container.querySelector<HTMLInputElement>('input[placeholder="固定文本"]')!;
  return update(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('列表权限与查看权限分别约束入口和编辑操作', async () => {
  const permissions = numberRuleAccess.permissions;
  await render(listPage, [permissions.list]);
  expect(container.textContent).toContain(rule.ruleKey);
  expect(button(rule.ruleKey)).toBeUndefined();
  expect(container.querySelector('button[title="查看引用情况"]')).toBeNull();
  await render(editPage, [permissions.list, permissions.detail]);
  expect(button('保存')).toBeUndefined();
  expect(button('添加格式段')).toBeUndefined();
  expect(container.querySelector<HTMLInputElement>('input[placeholder="固定文本"]')?.disabled).toBe(
    true,
  );
});

function initWorkspace() {
  useWorkbenchStore.getState().initWorkspace('base', {
    id: '31',
    number: 'base',
    name: '系统管理',
    domainNumber: 'sys',
    icon: '',
    iconColor: '',
    seq: 1,
    description: '',
  });
}

it('从投用检查按稳定功能键定位本地编号目录，新增也使用该范围', async () => {
  initWorkspace();
  await render(
    <NumberRuleListPage
      {...props}
      context={{ featureKey: reference.featureKey, revision: 'inspect' }}
    />,
  );
  expect(numberRuleApi.listPage).toHaveBeenCalledWith(
    expect.objectContaining({ featureId: reference.featureId }),
  );
  expect(container.textContent).toContain(reference.featureName);
  await click('新增');
  expect(useWorkbenchStore.getState().workspaces.base!.contentTabs.at(-1)?.context?.featureId).toBe(
    reference.featureId,
  );
});

it('投用检查的目标引用已移除时，明确提示当前显示范围', async () => {
  await render(
    <NumberRuleListPage
      {...props}
      context={{ featureKey: 'demo/office/removed', revision: 'inspect' }}
    />,
  );
  expect(container.textContent).toContain('未找到该功能的编号引用，当前显示全部功能');
});

it('编号引用预选当前树范围，作用域使用预选引用自己的候选', async () => {
  vi.mocked(numberRuleApi.references).mockResolvedValue([
    {
      ...reference,
      referenceKey: 'other',
      name: '其它编号',
      featureId: '99',
      allowedScopes: ['ORG'],
    },
    reference,
  ]);
  await render(
    <NumberRuleEditPage
      {...props}
      operationType={OperationType.ADDNEW}
      context={{ featureId: reference.featureId }}
    />,
  );
  expect(container.textContent).toContain('按基础资料分类');
  expect(container.textContent).not.toContain('按组织');
});

it('旧规则的作用域不再受支持时允许人工改正，不能悄悄替换已保存的作用域', async () => {
  vi.mocked(numberRuleApi.detail).mockResolvedValue({ ...rule, scopeType: 'GLOBAL' });
  await render(editPage);
  const selector = container.querySelector('.sm-number-rule-scope')!;
  expect(selector.textContent).toContain('GLOBAL');
  expect(selector.querySelector('input')?.disabled).toBe(false);
  await click('生成预览');
  expect(numberRuleApi.preview).not.toHaveBeenCalled();
  await click('保存');
  expect(numberRuleApi.save).not.toHaveBeenCalled();
});

it('启停携带选中的版本，设为默认还核对引用版本并说明已有分类不受影响', async () => {
  await render(listPage);
  const select = () =>
    update(() =>
      container.querySelector<HTMLInputElement>('thead input[type="checkbox"]')!.click(),
    );
  await select();
  await click('禁用');
  expect(numberRuleApi.setEnabled).toHaveBeenCalledWith(
    [{ id: rule.id, version: rule.version }],
    false,
  );
  await select();
  await click('设为默认');
  expect(confirmOperation.mock.calls.at(-1)?.[0].description).toContain('已有分类');
  expect(vi.mocked(numberRuleApi.setDefault).mock.calls[0]?.[0]).toEqual({
    id: rule.id,
    version: rule.version,
    referenceVersion: rule.referenceVersion,
  });
});

it('分类未授权时仅展示汇总，禁止使用缓存内的旧分类明细', async () => {
  await render(listPage);
  await click('2');
  await update(() => {});
  expect(document.body.textContent).toContain('已产生流水');
  expect(document.body.textContent).toContain('手工编号分类引用');
  expect(document.body.textContent).not.toContain('EQUIP');
});

it('已授权分类须有匹配的内部菜单才能定位，同一分类再次定位复用页签并更新范围', async () => {
  initWorkspace();
  client.setQueryData(
    ['current-user-permissions', basicDataAccess.prefix],
    [basicDataAccess.permissions.list],
  );
  await render(listPage);
  await click('2');
  await update(() => {});
  expect(document.body.textContent).toContain('EQUIP');
  expect(button('EQUIP')).toBeUndefined();
  await update(() => {
    client.setQueryData(menuQueryKeys.userByApp('base'), {
      routes: [
        {
          level: 1,
          number: 'basic_data',
          component: 'sys/base/basic-data',
          targetType: 'INTERNAL_PAGE',
        },
      ],
    });
  });
  const tabs = () =>
    useWorkbenchStore
      .getState()
      .workspaces.base!.contentTabs.filter((tab) => tab.componentKey === 'sys/base/basic-data');
  await click('EQUIP');
  const first = tabs()[0]!.context!;
  expect(first.categoryId).toBe('51');
  await click('2');
  await update(() => {});
  await click('EQUIP');
  expect(tabs()).toHaveLength(1);
  expect(tabs()[0]?.context?.revision).not.toBe(first.revision);
});

it('添加格式段时插入在顺序号之前，移动操作仍针对原先选中的顺序号', async () => {
  await render(editPage);
  const rows = () => [
    ...container.querySelectorAll('.sm-number-rule-segments tbody tr[data-row-key]'),
  ];
  await update(() => rows()[1]!.querySelector<HTMLInputElement>('input[type="checkbox"]')!.click());
  await click('生成预览');
  expect(container.textContent).toContain('BD-0001');
  await click('添加格式段');
  expect(container.textContent).not.toContain('BD-0001');
  expect(button('下移')?.disabled).toBe(true);
  await click('上移');
  expect(rows()[1]?.textContent).toContain('顺序号');
  expect(rows()[1]?.querySelector<HTMLInputElement>('input[type="checkbox"]')?.checked).toBe(true);
});

it('编辑期间分类刚绑定的规则也须重新确认，不用旧引用数决定是否提示', async () => {
  vi.mocked(numberRuleApi.detail).mockResolvedValueOnce({
    ...rule,
    hasCounter: false,
    usageCount: '0',
  });
  await render(editPage);
  vi.mocked(numberRuleApi.detail).mockResolvedValueOnce({ ...rule, hasCounter: false });
  await editPrefix('NEW');
  confirmOperation.mockResolvedValueOnce(false);
  await click('保存');
  expect(confirmOperation.mock.calls[0]?.[0].description).toContain('2 处引用');
  expect(numberRuleApi.save).not.toHaveBeenCalled();
});

it('旧预览迟到不覆盖已修改模板，取消调整保留草稿且不会保存', async () => {
  let resolvePreview: (value: string) => void;
  vi.mocked(numberRuleApi.preview).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        resolvePreview = resolve;
      }),
  );
  await render(editPage);
  await click('生成预览');
  await editPrefix('DEV');
  await update(() => resolvePreview('BD-0001'));
  expect(container.textContent).not.toContain('BD-0001');
  expect(container.textContent).toContain('首号长度 8 / 64');
  confirmOperation.mockResolvedValueOnce(false);
  await click('保存');
  expect(confirmOperation.mock.calls[0]?.[0].description).toContain('已产生流水');
  expect(numberRuleApi.save).not.toHaveBeenCalled();
  await click('保存');
  expect(vi.mocked(numberRuleApi.save).mock.calls[0]?.[0].segments[0]?.value).toBe('DEV');
});

it('首号容量含实际起始值、分隔符与重复变量，变更类型后不提交旧值', () => {
  const sequence = { ...rule.segments[1]!, length: 2, value: 'old', format: 'yyyy' };
  const variable = {
    ...rule.segments[0]!,
    segmentType: 'VARIABLE' as const,
    value: 'category.number',
  };
  expect(formatBudget([variable, variable, sequence], 1234)).toEqual({
    used: 6,
    available: 58,
    variableCount: 2,
  });
  expect(formatError([sequence], reference, 'DAY', 1)).toContain('系统日期');
  expect(formatError([{ ...sequence, separator: ' ' }], reference, 'NEVER', 1)).toContain('空白');
  expect(formatError([{ ...variable, separator: '/' }, sequence], reference, 'NEVER', 1)).toContain(
    '分隔符',
  );
  expect(normalizeSegments([sequence])).toEqual([
    { sort: 1, segmentType: 'SEQUENCE', length: 2, separator: '' },
  ]);
});

it('随方案发布的规则仍能查看使用对象，不能在本地修改', async () => {
  const managed = { ...rule, managed: true, defaultRule: true, ruleSource: 'MANAGED' as const };
  vi.mocked(numberRuleApi.detail).mockResolvedValue(managed);
  vi.mocked(numberRuleApi.listPage).mockResolvedValue({
    records: [managed],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  vi.mocked(numberRuleApi.usage).mockResolvedValue({
    defaultRule: true,
    referenceName: reference.name,
    managed: true,
    designName: '出差申请',
    automaticCount: 0,
    manualCount: 0,
    hasCounter: true,
    categoriesVisible: false,
    categories: [],
  });
  await render(listPage);
  expect(container.textContent).toContain('随方案升级');
  await update(() =>
    container.querySelector<HTMLButtonElement>('button[title="查看引用情况"]')!.click(),
  );
  expect(document.body.textContent).toContain('出差申请');
  await render(editPage);
  expect(button('保存')).toBeUndefined();
  expect(button('添加格式段')).toBeUndefined();
});
