// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { renderToStaticMarkup } from 'react-dom/server';
import { ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import * as userApi from '@/api/user';
import { useUserStore } from '@/stores/user';
import type { UserInfoVO } from '@/types/api';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { userQueryKeys } from '../user/queryKeys';
import OrgListPage from './OrgListPage';
import OrgEditModal from './OrgEditModal';
import { orgAccess } from './permissions';
import { orgApi } from './api';
import { orgQueryKeys } from './queryKeys';
import { useOrgRefSelector } from './refSelector/useOrgRefSelector';
import type { OrgImpactVO, OrgListVO, OrgTreeNode } from './types';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));

const permissionsKey = ['current-user-permissions', orgAccess.prefix];
const currentUser: UserInfoVO = {
  id: 'user',
  administrator: false,
  username: 'org-manager',
  name: '管理员',
  avatar: '',
  themeColor: 'blue',
  currentOrgId: '2',
  currentOrgName: '公司一',
  assignments: [],
};
const company: OrgListVO = {
  id: '2',
  number: 'C1',
  name: '公司一',
  namePath: '集团/公司一',
  numberPath: 'GROUP/C1',
  orgType: 'COMPANY',
  sort: 10,
  enabled: true,
  archived: false,
  version: 8,
};
const companyTwo: OrgListVO = {
  ...company,
  id: '3',
  name: '公司二',
  number: 'C2',
  namePath: '集团/公司二',
  numberPath: 'GROUP/C2',
  version: 22,
};
const firstTree: OrgTreeNode = {
  id: '1',
  number: 'GROUP',
  name: '总部',
  orgType: 'GROUP',
  enabled: true,
  archived: false,
  children: [
    {
      ...company,
      children: [
        {
          ...company,
          id: '4',
          number: 'TEAM',
          name: '营销部',
          orgType: 'DEPARTMENT',
          children: [],
        },
      ],
    },
    { ...companyTwo, children: [] },
  ],
};
const impact: OrgImpactVO = {
  items: [company, companyTwo].map(({ id, namePath, numberPath }) => ({
    id,
    namePath,
    numberPath,
    targetNamePath: namePath,
    targetNumberPath: numberPath,
  })),
  structureChanged: false,
  primaryUserCount: 3,
  enabledPrimaryUserCount: 0,
  secondaryUserCount: 5,
  descendantCount: 3,
  references: [{ label: '数据范围', count: 2 }],
  blockers: [],
};

let container: HTMLDivElement;
let root: Root;
let client: QueryClient;
beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.appendChild(container);
  root = createRoot(container);
  client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity }, mutations: { retry: false } },
  });
  client.setQueryData(permissionsKey, ['*']);
  mocks.confirm.mockResolvedValue(true);
  vi.spyOn(orgApi, 'tree').mockResolvedValue([firstTree]);
  vi.spyOn(orgApi, 'listPage').mockImplementation(async ({ pageNum, pageSize }) => ({
    pageNum,
    pageSize,
    total: 21,
    records: [pageNum === 1 ? company : companyTwo],
  }));
  vi.spyOn(orgApi, 'previewState').mockResolvedValue(impact);
  vi.spyOn(orgApi, 'changeState').mockResolvedValue('');
  vi.spyOn(orgApi, 'detail').mockResolvedValue(company);
  vi.spyOn(orgApi, 'previewSave').mockResolvedValue({
    ...impact,
    structureChanged: true,
    items: [{ ...impact.items[0]!, targetNamePath: '集团/新名称' }],
  });
  vi.spyOn(orgApi, 'save').mockResolvedValue(company.id);
});
afterEach(async () => {
  await act(async () => root.unmount());
  useUserStore.getState().clearUser();
  client.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

async function settle() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 20));
  });
}
async function mount(content: ReactNode) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          {content}
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
  await settle();
}
async function list() {
  await mount(
    <OrgListPage
      appNumber="base"
      componentKey="sys/base/org"
      tabKey="org"
      active
      title="组织管理"
    />,
  );
  await settle();
}
function button(label: string) {
  return [...document.querySelectorAll<HTMLButtonElement>('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
}
async function click(element: HTMLElement) {
  await act(async () => element.click());
  await settle();
}
function selectRow(id: string) {
  return click(
    container.querySelector<HTMLInputElement>(
      'tr[data-row-key="' + id + '"] input[type="checkbox"]',
    )!,
  );
}
async function input(element: HTMLInputElement, value: string) {
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(element, value);
    element.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('同一次跨页勾选用于影响预览和带版本的执行，刷新组织与用户缓存', async () => {
  const keys = [
    userQueryKeys.list({ orgId: '1' }),
    userQueryKeys.detail('user'),
    userQueryKeys.roleAssignmentWorkspace('user'),
    ['authorization-query', 'members', 'role'],
  ];
  for (const key of keys) client.setQueryData(key, { old: true });
  await list();
  await selectRow('2');
  await click(container.querySelector<HTMLElement>('.ant-pagination-item-2 [role="button"]')!);
  await vi.waitFor(async () => {
    await settle();
    expect(orgApi.listPage).toHaveBeenLastCalledWith(expect.objectContaining({ pageNum: 2 }));
    expect(button(companyTwo.number)).toBeTruthy();
  });
  await selectRow('3');
  await click(button('禁用')!);
  const command = {
    items: [
      { id: '2', version: 8 },
      { id: '3', version: 22 },
    ],
  };
  expect(orgApi.previewState).toHaveBeenCalledWith('disable', command);
  expect(orgApi.changeState).toHaveBeenCalledWith('disable', command);
  const options = mocks.confirm.mock.calls[0]![0];
  expect(options.title).toContain('2 个组织');
  const summary = renderToStaticMarkup(options.description);
  expect(summary).toContain('集团/公司一');
  expect(summary).toContain('集团/公司二');
  expect(summary).toContain('数据范围 2');
  for (const key of keys) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
  expect(orgApi.tree).toHaveBeenCalledTimes(2);
  expect(button('禁用')!.disabled).toBe(true);
});

it.each(['禁用', '启用'])('%s其他任职组织后同步个人信息，不改变当前组织', async (label) => {
  const secondary = {
    id: 'assignment',
    org: { id: company.id, number: company.number, name: company.name },
    orgNamePath: company.namePath,
    isOrgLeader: false,
    isPrimary: false,
  };
  const enabled = label === '禁用';
  const user = {
    ...currentUser,
    currentOrgId: companyTwo.id,
    currentOrgName: companyTwo.name,
    assignments: enabled ? [secondary] : [],
  };
  useUserStore.getState().setSession(user, 'session');
  const updated = { ...user, assignments: enabled ? [] : [secondary] };
  vi.mocked(orgApi.listPage).mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: [{ ...company, enabled }],
  });
  vi.spyOn(userApi, 'getCurrentSession').mockResolvedValue({
    code: 0,
    msg: '',
    traceId: null,
    feedbackLevel: null,
    data: { user: updated, csrfToken: 'session' },
  });
  await list();
  await selectRow(company.id);
  await click(button(label)!);
  expect(orgApi.changeState).toHaveBeenCalledOnce();
  expect(useUserStore.getState().userInfo).toEqual(updated);
});

it.each(['禁用', '封存'])('%s当前任职时预告切换，成功后只标记失效，保留原页面', async (label) => {
  useUserStore.getState().setSession(currentUser, 'session');
  await list();
  await selectRow('2');
  await click(button(label)!);
  const summary = renderToStaticMarkup(mocks.confirm.mock.calls[0]![0].description);
  expect(summary).toContain('包含当前任职组织');
  expect(orgApi.changeState).toHaveBeenCalledOnce();
  expect(mocks.feedback.warning).toHaveBeenCalledWith(
    expect.stringContaining(`当前任职组织已${label}，请从右上角头像切换组织`),
    { autoClose: false },
  );
  expect(client.getQueryState(permissionsKey)?.isInvalidated).toBe(true);
  expect(client.getQueryState(orgQueryKeys.tree(false))?.isInvalidated).toBe(true);
  expect(orgApi.tree).toHaveBeenCalledTimes(1);
  expect(orgApi.listPage).toHaveBeenCalledTimes(1);
  expect(useUserStore.getState().userInfo).toBe(currentUser);
});

it('封存预览故障、业务阻断和取消确认都不能提交，旧勾选保留供重试', async () => {
  vi.mocked(orgApi.previewState)
    .mockRejectedValueOnce(new Error('断线'))
    .mockResolvedValueOnce({ ...impact, blockers: ['存在启用主职用户'] });
  await list();
  await selectRow('2');
  await click(button('封存')!);
  expect(mocks.feedback.fromError).toHaveBeenCalledOnce();
  expect(mocks.confirm).not.toHaveBeenCalled();
  await click(button('封存')!);
  expect(renderToStaticMarkup(mocks.confirm.mock.calls[0]![0].description)).toContain(
    '存在启用主职用户',
  );
  mocks.confirm.mockResolvedValueOnce(false);
  await click(button('封存')!);
  expect(orgApi.changeState).not.toHaveBeenCalled();
  expect(button('封存')!.disabled).toBe(false);
});

it('仅查询权限不提供编码操作，只有详情权限时可读不可改', async () => {
  client.setQueryData(permissionsKey, [orgAccess.permissions.listPage]);
  await list();
  expect(button(company.number)).toBeUndefined();
  expect(button('编辑')).toBeUndefined();
  await act(async () => {
    client.setQueryData(permissionsKey, [
      orgAccess.permissions.listPage,
      orgAccess.permissions.detail,
    ]);
  });
  await settle();
  await click(button(company.number)!);
  expect(button('关闭')).toBeTruthy();
  expect(button('保存')).toBeUndefined();
  expect(document.querySelector<HTMLInputElement>('.sm-modal-edit input')!.disabled).toBe(true);
  expect(orgApi.save).not.toHaveBeenCalled();
});

it('封存组织可看详情和解封，禁止启用和编辑', async () => {
  const archived = { ...company, enabled: false, archived: true };
  vi.mocked(orgApi.listPage).mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: [archived],
  });
  vi.mocked(orgApi.detail).mockResolvedValue(archived);
  await list();
  await selectRow('2');
  for (const label of ['编辑', '启用', '禁用', '封存']) expect(button(label)!.disabled).toBe(true);
  expect(button('解封')!.disabled).toBe(false);
  await click(button(company.number)!);
  expect(button('保存')).toBeUndefined();
  expect(button('关闭')).toBeTruthy();
});

it('左树折叠后仍能定位后代，清空恢复折叠，手工刷新重读树表', async () => {
  await list();
  const tree = container.querySelector<HTMLElement>('.ant-tree')!;
  expect(tree.textContent).toContain('营销部');
  await click(tree.querySelector<HTMLElement>('.ant-tree-switcher_open')!);
  expect(tree.textContent).not.toContain('营销部');
  const search = container.querySelector<HTMLInputElement>('.sm-org-tree-search input')!;
  await input(search, 'TEAM');
  expect(tree.textContent).toContain('营销部');
  await input(search, '');
  expect(tree.textContent).not.toContain('营销部');
  await click(button('刷新')!);
  expect(orgApi.tree).toHaveBeenCalledTimes(2);
  expect(orgApi.listPage).toHaveBeenCalledTimes(2);
});

it.each(['原组织', '已切换', '新会话'])(
  '组织改名仅同步同一会话的组织资料（%s）',
  async (context) => {
    useUserStore.getState().setSession(currentUser, 'session');
    const user = {
      ...currentUser,
      currentOrgName: '新名称',
      companyName: '新名称',
      rootOrgName: '集团',
    };
    const current = {
      ...currentUser,
      themeColor: 'red',
      ...(context === '已切换' && { currentOrgId: '3', currentOrgName: '公司二' }),
    };
    const read = vi.spyOn(userApi, 'getCurrentSession').mockImplementation(async () => {
      useUserStore.getState().setSession(current, context === '新会话' ? 'other' : 'session');
      return {
        code: 0,
        msg: '',
        traceId: null,
        feedbackLevel: null,
        data: { user, csrfToken: 'session' },
      };
    });
    await list();
    await click(button(company.number)!);
    const name = [...document.querySelectorAll<HTMLInputElement>('.sm-modal-edit input')].find(
      (item) => item.value === company.name,
    )!;
    await input(name, '新名称');
    await click(button('保存')!);
    expect(read).toHaveBeenCalledOnce();
    expect(useUserStore.getState().userInfo).toEqual(
      context === '原组织' ? { ...user, themeColor: 'red' } : current,
    );
  },
);

it('移入另一个上级时连同确认过的目标版本 0 一并保存', async () => {
  vi.spyOn(orgApi, 'parentListPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 1,
    records: [companyTwo],
  });
  vi.mocked(orgApi.previewSave).mockResolvedValue({
    ...impact,
    structureChanged: true,
    items: [
      {
        ...impact.items[0]!,
        targetNamePath: '集团/公司二/公司一',
        targetNumberPath: 'GROUP/C2/C1',
        targetParentVersion: 0,
      },
    ],
  });
  await mount(<OrgEditModal open orgId="2" onClose={vi.fn()} onSaved={vi.fn()} readOnly={false} />);
  await click(document.querySelector<HTMLElement>('.sm-ref-selector-trigger-btn')!);
  const candidate = await vi.waitFor(() => {
    const row = document.querySelector<HTMLElement>('tr[data-row-key="3"]');
    expect(row).toBeTruthy();
    return row!;
  });
  await act(async () => {
    candidate.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  await settle();
  await click(button('保存')!);
  const request = vi.mocked(orgApi.previewSave).mock.calls[0]![0];
  expect(request.parentId).toBe(companyTwo.id);
  expect(vi.mocked(orgApi.save).mock.calls[0]![0]).toEqual({ ...request, targetParentVersion: 0 });
});

it('调整上级时提示层级变化对数据授权的影响', async () => {
  vi.mocked(orgApi.detail).mockResolvedValue({
    ...company,
    parent: { id: firstTree.id, name: firstTree.name, number: firstTree.number },
    parentType: firstTree.orgType,
  });
  mocks.confirm.mockResolvedValueOnce(false);
  await mount(<OrgEditModal open orgId="2" onClose={vi.fn()} onSaved={vi.fn()} readOnly={false} />);
  await click(document.querySelector<HTMLElement>('.sm-ref-selector-trigger-clear')!);
  await click(button('保存')!);
  expect(renderToStaticMarkup(mocks.confirm.mock.calls[0]![0].description)).toContain(
    '按“当前组织及下级”授权的可见范围将随新层级变化',
  );
  expect(orgApi.save).not.toHaveBeenCalled();
});

it('结构变更使用一次表单快照，预览失败与取消后仍保留原始版本和修改', async () => {
  const onSaved = vi.fn().mockRejectedValue(new Error('刷新失败'));
  vi.mocked(orgApi.previewSave).mockRejectedValueOnce(
    new ApiError({ source: 'API', apiCode: 100409, message: '版本冲突' }),
  );
  await mount(<OrgEditModal open orgId="2" onClose={vi.fn()} onSaved={onSaved} readOnly={false} />);
  const name = [...document.querySelectorAll<HTMLInputElement>('.sm-modal-edit input')].find(
    (item) => item.value === company.name,
  )!;
  await input(name, '新名称');
  await click(button('保存')!);
  expect(orgApi.save).not.toHaveBeenCalled();
  expect(mocks.feedback.fromError).toHaveBeenCalledOnce();
  mocks.confirm.mockResolvedValueOnce(false);
  await click(button('保存')!);
  expect(orgApi.save).not.toHaveBeenCalled();
  expect(name.value).toBe('新名称');
  const summary = renderToStaticMarkup(mocks.confirm.mock.calls[0]![0].description);
  expect(summary).toContain('集团/新名称');
  expect(summary).not.toContain('当前组织及下级');
  await click(button('保存')!);
  const payload = vi.mocked(orgApi.previewSave).mock.calls[2]![0];
  expect(payload).toMatchObject({ version: 8, id: '2', name: '新名称' });
  expect(vi.mocked(orgApi.save).mock.calls[0]![0]).toEqual(payload);
  expect(onSaved).toHaveBeenCalledOnce();
  expect(mocks.feedback.warning).toHaveBeenCalledWith(expect.stringContaining('操作已成功'));
  expect(mocks.feedback.success).not.toHaveBeenCalled();
});

it('详情未完成时不允许编辑，纯描述变更不需要影响预览', async () => {
  let complete!: (record: OrgListVO) => void;
  vi.mocked(orgApi.detail).mockReturnValueOnce(
    new Promise((resolve) => {
      complete = resolve;
    }),
  );
  await mount(<OrgEditModal open orgId="2" onClose={vi.fn()} onSaved={vi.fn()} readOnly={false} />);
  expect(button('保存')!.disabled).toBe(true);
  await act(async () => complete(company));
  await settle();
  const description = document.querySelector<HTMLTextAreaElement>('.sm-modal-edit textarea')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
      description,
      '说明',
    );
    description.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await click(button('保存')!);
  expect(orgApi.previewSave).not.toHaveBeenCalled();
  expect(orgApi.save).toHaveBeenCalledOnce();
  expect(vi.mocked(orgApi.save).mock.calls[0]![0]).toMatchObject({
    description: '说明',
    parentId: undefined,
  });
  expect(client.getQueryData(orgQueryKeys.detail('2'))).toEqual(company);
});

it('上级树失败可重试，切换组织类型同步更新左树、排除当前分支及候选查询', async () => {
  vi.mocked(orgApi.tree).mockRejectedValueOnce(new Error('组织树离线'));
  vi.spyOn(orgApi, 'parentListPage').mockResolvedValue({
    pageNum: 1,
    pageSize: 20,
    total: 0,
    records: [],
  });
  function ParentSelector({ companyOnly }: { companyOnly: boolean }) {
    const selector = useOrgRefSelector(companyTwo.id, true, companyOnly ? 'COMPANY' : 'DEPARTMENT');
    return (
      <>
        <div>{JSON.stringify(selector.treeData)}</div>
        {selector.treeState?.error && <button onClick={selector.treeState.onRetry}>重试</button>}
        <button
          onClick={() =>
            void selector.fetchFn({ pageNum: 1, pageSize: 20, parentId: firstTree.id })
          }
        >
          查询
        </button>
      </>
    );
  }
  await mount(<ParentSelector companyOnly />);
  await click(button('重试')!);
  expect(container.textContent).toContain('公司一');
  expect(container.textContent).not.toContain('公司二');
  expect(container.textContent).not.toContain('营销部');
  await click(button('查询')!);
  expect(orgApi.parentListPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      childType: 'COMPANY',
      excludedId: companyTwo.id,
      parentId: firstTree.id,
    }),
  );
  await mount(<ParentSelector companyOnly={false} />);
  expect(container.textContent).toContain('营销部');
  expect(container.textContent).not.toContain('公司二');
  await click(button('查询')!);
  expect(orgApi.parentListPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      childType: 'DEPARTMENT',
      excludedId: companyTwo.id,
    }),
  );
});

it('显示封存后首个根变化时保留已选根，清空搜索后恢复该范围', async () => {
  const archivedRoot = { ...firstTree, id: 'old', archived: true, children: [] };
  vi.mocked(orgApi.tree).mockImplementation(async (history) =>
    history ? [archivedRoot, firstTree] : [firstTree],
  );
  await list();
  const toggle = [...container.querySelectorAll('label')].find(
    (label) => label.textContent === '显示封存',
  )!;
  await click(toggle.querySelector('input')!);
  await settle();
  expect(orgApi.listPage).toHaveBeenLastCalledWith(
    expect.objectContaining({
      parentId: firstTree.id,
      showArchived: true,
    }),
  );
  const search = container.querySelector<HTMLInputElement>(
    'input[placeholder="全局搜索编码/名称/长名称"]',
  )!;
  await input(search, '公司');
  await act(async () =>
    search.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }),
    ),
  );
  await settle();
  expect(orgApi.listPage).toHaveBeenLastCalledWith(expect.objectContaining({ keyword: '公司' }));
  await click(
    container.querySelector<HTMLElement>('.sm-list-filter-search .ant-input-clear-icon')!,
  );
  expect(
    client.getQueryCache().findAll({ type: 'active', queryKey: orgQueryKeys.lists() })[0]!.queryKey,
  ).toEqual(
    expect.arrayContaining([
      expect.objectContaining({ parentId: firstTree.id, showArchived: true }),
      '',
    ]),
  );
});
