// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { designKeys } from '../design/queryKeys';
import { FLOW_SCHEMA_VERSION } from '../design/types';
import { designAccess } from '../design/permissions';
import { leave } from '../design/__fixtures__/business';
import { managementKeys } from './queryKeys';
import { managementAccess } from './permissions';
import ManagementEditPage from './ManagementEditPage';
import type { BindingDetail } from './types';

const versions = vi.hoisted(() => vi.fn());
const listDefinitions = vi.hoisted(() => vi.fn());
const save = vi.hoisted(() => vi.fn());
const warning = vi.hoisted(() => vi.fn());
const loadDetail = vi.hoisted(() => vi.fn());
const user = vi.hoisted(() => ({ administrator: true }));
vi.mock('./api', () => ({ managementApi: { save, detail: loadDetail } }));
vi.mock('../design/api', () => ({
  designApi: { versions, listPage: listDefinitions, businesses: async () => [leaveWithAmount] },
}));
vi.mock('../design/ReadOnlyFlow', () => ({ default: () => <span>版本图</span> }));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ exit: vi.fn(), afterSave: vi.fn() }),
}));
vi.mock('@/domain/common/page/tab/useBeforeCloseGuard', () => ({ useBeforeCloseGuard: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ warning }),
}));
vi.mock('@/domain/sys/base/org/refSelector/useAvailableOrgRefSelector', () => ({
  useAvailableOrgRefSelector: (modalTitle: string) => ({ modalTitle }),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({
    value,
    onChange,
    modalTitle,
    fetchFn,
  }: {
    value?: { id: string; name: string };
    onChange: (value: object | null) => void;
    modalTitle: string;
    fetchFn: (form: { parentId: string; pageNum: number; pageSize: number }) => Promise<unknown>;
  }) => (
    <>
      <button type="button" onClick={() => onChange(null)}>
        {value?.name ?? '未选择'}
      </button>
      {modalTitle === '选择流程' && (
        <button
          type="button"
          onClick={() => void fetchFn({ parentId: 'all', pageNum: 1, pageSize: 20 })}
        >
          查全部流程
        </button>
      )}
      {value && 'businessType' in value && (
        <>
          <button type="button" onClick={() => onChange({ ...value, code: 'LEAVE' })}>
            重选该流程
          </button>
          <button
            type="button"
            onClick={() => onChange({ ...value, id: 'annual', name: '年假流程' })}
          >
            改选其他流程
          </button>
        </>
      )}
    </>
  ),
}));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => user.administrator,
  useUserStore: (selector: (state: object) => unknown) =>
    selector({ userInfo: { currentOrgId: '20', currentOrgName: '当前部门' } }),
}));

const detail: BindingDetail = {
  id: 'scheme',
  name: '请假方案',
  definition: { id: 'leave', name: '请假流程', businessType: 'demo.office.leave' },
  org: null,
  releaseId: 'v2',
  publishedVersion: 2,
  priority: 100,
  condition: '',
  includeChildren: false,
  enabled: false,
  version: 3,
};
const key = designKeys.versions('leave');
const released = [
  {
    id: 'v2',
    name: '审批新版',
    publishedVersion: 2,
    model: JSON.stringify({ schemaVersion: FLOW_SCHEMA_VERSION, nodes: [], edges: [] }),
  },
];
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
beforeEach(() => {
  installJsdomBrowserStubs();
  user.administrator = true;
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  for (const access of [designAccess, managementAccess])
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  client.setQueryData(designKeys.businesses, []);
  client.setQueryData(managementKeys.detail(detail.id), detail);
  client.setQueryData(key, released);
});
afterEach(() => {
  act(() => root.unmount());
  host.remove();
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
async function render(operationType: OperationType) {
  await act(async () =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider client={client}>
          <ManagementEditPage
            appNumber="app"
            tabKey="tab"
            componentKey="management"
            title="流程方案"
            active
            billId={operationType === OperationType.ADDNEW ? undefined : detail.id}
            operationType={operationType}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}

const condition = JSON.stringify({
  logic: 'AND',
  rules: [{ field: 'amount', operator: 'GT', value: '200' }],
});
const leaveWithAmount = { ...leave, conditionFields: { amount: 'NUMBER' } };
async function renderConditionalBinding() {
  client.setQueryData(designKeys.businesses, [leaveWithAmount]);
  client.setQueryData(managementKeys.detail(detail.id), { ...detail, condition });
  await render(OperationType.EDIT);
  // 表单初值回填后，联动的流程与发布版本由 useWatch 同步。
  await vi.waitFor(async () => {
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(host.textContent).toContain('V2 · 审批新版');
  });
  return host.querySelector<HTMLInputElement>('[aria-label="启动条件"]')!;
}
const button = (label: string, parent: ParentNode = host) =>
  Array.from(parent.querySelectorAll('button')).find((item) => item.textContent === label)!;

function editAmount(next: string) {
  const amount = document.body.querySelector<HTMLInputElement>('[placeholder="输入数值"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(amount, next);
    amount.dispatchEvent(new Event('input', { bubbles: true }));
  });
  return amount;
}

it('后台刷新时不能把弹窗里的启动条件写入新版本，取消后同步最新方案', async () => {
  const trigger = await renderConditionalBinding();
  expect(trigger.disabled).toBe(false);
  expect(trigger.value).toContain('200');
  act(() => trigger.click());
  const amount = editAmount('250');
  await act(async () => {
    client.setQueryData(managementKeys.detail(detail.id), {
      ...detail,
      version: 4,
      condition: condition.replace('200', '500'),
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(amount.value).toBe('250');
  expect(button('确定', document.body).disabled).toBe(true);
  expect(trigger.value).toContain('200');
  act(() => button('取消', document.body).click());
  expect(trigger.value).toContain('500');
  expect(save).not.toHaveBeenCalled();
});
it('方案详情明确拒绝时隐藏条件弹窗，重试加载新版后不能套用原输入', async () => {
  const trigger = await renderConditionalBinding();
  act(() => trigger.click());
  editAmount('250');
  loadDetail
    .mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝' }))
    .mockResolvedValueOnce({ ...detail, version: 4, condition: condition.replace('200', '500') });
  const queryKey = managementKeys.detail(detail.id);
  await act(async () => {
    await client.invalidateQueries({ queryKey });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(host.textContent).toContain('加载失败');
  expect(document.body.querySelector('[role="dialog"]')).toBeNull();
  await act(async () => {
    button('重试').click();
    await vi.waitFor(() => expect(client.getQueryState(queryKey)?.status).toBe('success'));
  });
  expect(document.body.querySelector<HTMLInputElement>('[placeholder="输入数值"]')?.value).toBe(
    '250',
  );
  expect(button('确定', document.body).disabled).toBe(true);
  act(() => button('取消', document.body).click());
  expect(host.querySelector<HTMLInputElement>('[aria-label="启动条件"]')?.value).toContain('500');
  expect(save).not.toHaveBeenCalled();
});
it('确认条件后再次打开并取消不能释放已编辑的方案快照', async () => {
  const trigger = await renderConditionalBinding();
  act(() => trigger.click());
  editAmount('250');
  act(() => button('确定', document.body).click());
  expect(trigger.value).toContain('250');
  act(() => trigger.click());
  editAmount('300');
  act(() => button('取消', document.body).click());
  await act(async () => {
    client.setQueryData(managementKeys.detail(detail.id), {
      ...detail,
      version: 4,
      condition: condition.replace('200', '500'),
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(trigger.value).toContain('250');
  expect(host.textContent).toContain('流程方案已发生变化');
});
it('重选同 ID 流程保留发布版本与启动条件，保存时仍提交原条件', async () => {
  const trigger = await renderConditionalBinding();
  act(() => button('重选该流程').click());
  expect(trigger.value).toContain('200');
  expect(host.textContent).toContain('V2 · 审批新版');
  save.mockResolvedValue({ ...detail, condition, version: 4 });
  await act(async () => button('保存').click());
  await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());
  expect(save.mock.lastCall?.[0]).toMatchObject({
    definitionId: 'leave',
    releaseId: 'v2',
    condition,
  });
});
it.each(['改选其他流程', '请假流程'])('切换或清空流程时重置版本与条件（%s）', async (label) => {
  const trigger = await renderConditionalBinding();
  client.setQueryData(designKeys.versions('annual'), []);
  act(() => button(label).click());
  expect(trigger.value).toBe('');
  expect(host.textContent).not.toContain('V2 · 审批新版');
});
it('新增方案默认当前组织', async () => {
  await render(OperationType.ADDNEW);
  expect(host.textContent).toContain('当前部门');
});
it.each([
  {
    selector: 'input[id$="_name"]',
    value: '草'.repeat(121),
    message: '方案名称最多填写 120 个字符',
  },
  {
    selector: 'input[id$="_priority"]',
    value: '2147483648',
    message: '优先级须为 -2147483648 至 2147483647 之间的整数',
  },
])('方案校验失败时不写入，提示 $message', async ({ selector, value, message }) => {
  await render(OperationType.EDIT);
  const input = host.querySelector<HTMLInputElement>(selector)!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => button('保存').click());
  expect(save).not.toHaveBeenCalled();
  expect(warning).toHaveBeenCalledWith(message);
});
it.each([true, false])(
  '受限版本授权状态为 %s 时非管理员只能查阅已有方案',
  async (automationAuthorized) => {
    user.administrator = false;
    client.setQueryData(managementKeys.detail(detail.id), {
      ...detail,
      org: { id: '20', name: '当前部门' },
      automationAuthorized,
    });
    await render(OperationType.EDIT);
    expect(host.textContent).toContain('仅管理员可维护');
    expect(button('保存')).toBeUndefined();
  },
);
it('方案详情权失效后不得继续查询其流程版本', async () => {
  await render(OperationType.EDIT);
  await act(async () => {
    client.setQueryData(
      ['current-user-permissions', managementAccess.prefix],
      [managementAccess.permissions.save],
    );
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(host.textContent).toContain('无权打开流程方案');
  await act(async () => {
    await client.invalidateQueries({ queryKey: key });
  });
  expect(versions).not.toHaveBeenCalled();
});

it.each([true, false])(
  '新增方案在全部范围也只能选择当前可见业务，目录有候选：%s',
  async (visible) => {
    listDefinitions.mockResolvedValue({ records: [], total: 0, pageNum: 1, pageSize: 20 });
    client.setQueryData(designKeys.businesses, visible ? [leave] : []);
    await render(OperationType.ADDNEW);
    act(() => button('查全部流程').click());
    expect(listDefinitions).toHaveBeenCalledExactlyOnceWith({
      pageNum: 1,
      pageSize: 20,
      businessTypes: visible ? [leave.key] : [],
    });
  },
);

it('旧方案可继续维护隐藏业务的启动条件，改选其他流程后不沿用原字段', async () => {
  client.setQueryData(managementKeys.detail(detail.id), {
    ...detail,
    condition,
    boundBusiness: { ...leaveWithAmount, directoryHidden: true },
  });
  client.setQueryData(designKeys.versions('annual'), []);
  await render(OperationType.EDIT);
  const trigger = host.querySelector<HTMLInputElement>('[aria-label="启动条件"]')!;
  expect(host.textContent).toContain('请假申请（目录已隐藏）');
  expect(trigger.disabled).toBe(false);
  expect(trigger.value).toContain('200');
  await act(async () => button('改选其他流程').click());
  // RefSelector 先回写对象，Form.useWatch 在后续渲染中同步新流程的业务字段。
  await vi.waitFor(() => {
    expect(host.textContent).not.toContain('目录已隐藏');
    expect(host.querySelector<HTMLInputElement>('[aria-label="启动条件"]')!.disabled).toBe(true);
  });
});

const org = { id: '32', name: '指定部门' };
it.each([
  { scope: '全部组织', initialOrg: null, clear: false },
  { scope: '指定组织', initialOrg: org, clear: false },
  { scope: '清空指定组织', initialOrg: org, clear: true },
])('$scope 时按引用对象回显，保存只提交外键', async ({ initialOrg, clear }) => {
  client.setQueryData(managementKeys.detail(detail.id), {
    ...detail,
    org: initialOrg,
    includeChildren: !!initialOrg,
  });
  const target = clear ? null : initialOrg;
  const saved = { ...detail, org: target, includeChildren: !!target, version: 4 };
  save.mockResolvedValue(saved);
  await render(OperationType.EDIT);
  expect(host.textContent).toContain('请假流程');
  expect(host.textContent).not.toContain('当前部门');
  expect(button(initialOrg?.name ?? '未选择')).toBeDefined();
  if (clear) act(() => button(org.name).click());
  await act(async () => button('保存').click());
  await vi.waitFor(() => expect(save).toHaveBeenCalledOnce());
  expect(save.mock.lastCall?.[0]).toEqual({
    id: detail.id,
    version: detail.version,
    name: detail.name,
    definitionId: 'leave',
    releaseId: 'v2',
    priority: 100,
    condition: '',
    orgId: target?.id,
    includeChildren: !!target,
  });
  expect(client.getQueryData(managementKeys.detail(detail.id))).toEqual(saved);
});

it.each([OperationType.EDIT, OperationType.VIEW])(
  '%s 模式下版本查询被拒后撤下缓存的 V2 名称和图，重试成功恢复所选版本',
  async (operationType) => {
    versions
      .mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 403, message: '拒绝' }))
      .mockResolvedValueOnce(released);
    await render(operationType);
    // 表单回填后由 useWatch 加载版本，随后异步挂载只读图。
    await vi.waitFor(async () => {
      await act(async () => {
        await new Promise((resolve) => setTimeout(resolve, 0));
      });
      expect(host.textContent).toContain('V2 · 审批新版');
      expect(host.textContent).toContain('版本图');
    });
    await act(async () => {
      await client.invalidateQueries({ queryKey: key });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(host.textContent).toContain('版本不可用');
    expect(host.textContent).not.toContain('审批新版');
    expect(host.querySelector('[title*="审批新版"]')).toBeNull();
    expect(host.textContent).not.toContain('版本图');
    const retry = Array.from(host.querySelectorAll('button')).find(
      (button) => button.textContent === '重试',
    )!;
    expect(retry.disabled).toBe(false);
    await act(async () => {
      retry.click();
      await vi.waitFor(() => expect(client.getQueryState(key)?.status).toBe('success'));
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
    expect(host.textContent).toContain('V2 · 审批新版');
    expect(host.textContent).toContain('版本图');
  },
);
