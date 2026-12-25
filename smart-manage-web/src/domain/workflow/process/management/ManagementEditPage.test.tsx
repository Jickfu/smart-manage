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
import { designAccess } from '../design/permissions';
import { managementKeys } from './queryKeys';
import { managementAccess } from './permissions';
import ManagementEditPage from './ManagementEditPage';
import type { BindingDetail } from './types';

const versions = vi.hoisted(() => vi.fn());
const save = vi.hoisted(() => vi.fn());
vi.mock('./api', () => ({ managementApi: { save } }));
vi.mock('../design/api', () => ({ designApi: { versions, businesses: async () => [] } }));
vi.mock('../design/ReadOnlyFlow', () => ({ default: () => <span>版本图</span> }));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ exit: vi.fn(), afterSave: vi.fn() }),
}));
vi.mock('@/domain/common/page/tab/useBeforeCloseGuard', () => ({ useBeforeCloseGuard: vi.fn() }));
vi.mock('@/domain/sys/base/org/refSelector/useOrgRefSelector', () => ({
  useOrgRefSelector: () => ({}),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({ value, onChange }: { value?: { name: string }; onChange: (value: null) => void }) => (
    <button type="button" onClick={() => onChange(null)}>
      {value?.name ?? '未选择'}
    </button>
  ),
}));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => true,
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
  { id: 'v2', name: '审批新版', publishedVersion: 2, model: '{"nodes":[],"edges":[]}' },
];
let host: HTMLDivElement;
let root: Root;
let client: QueryClient;
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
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

it('新增方案默认当前组织', async () => {
  await render(OperationType.ADDNEW);
  expect(host.textContent).toContain('当前部门');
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
  const button = (label: string) =>
    Array.from(host.querySelectorAll('button')).find((item) => item.textContent === label)!;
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
