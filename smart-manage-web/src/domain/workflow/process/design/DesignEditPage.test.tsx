// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ApiError } from '@/api/ApiError';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { OperationType } from '@/domain/common/page/types';
import DesignEditPage from './DesignEditPage';
import { designKeys } from './queryKeys';
import { designAccess } from './permissions';
import { createNode, newDraft } from './model';
import type { Definition, FlowModel } from './types';
import { expenseService, travel, leave } from './__fixtures__/business';

const state = vi.hoisted(() => ({ post: vi.fn(), canSave: true, administrator: false }));
vi.mock('@/api/request', () => ({ default: { post: state.post } }));
vi.mock('@/stores/user', () => ({
  selectIsAdministrator: () => false,
  useUserStore: () => state.administrator,
}));
vi.mock('@/domain/common/component/script/ScriptEditor', () => ({ default: () => null }));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ exit: vi.fn(), afterSave: vi.fn() }),
}));
vi.mock('@/domain/common/page/tab/useBeforeCloseGuard', () => ({ useBeforeCloseGuard: vi.fn() }));
vi.mock('@/domain/sys/base/user/refSelector/useUserRefSelector', () => ({
  useUserRefSelector: vi.fn(),
}));
vi.mock('@/domain/sys/base/role/refSelector/useRoleRefSelector', () => ({
  useRoleRefSelector: vi.fn(),
}));
vi.mock('./FlowCanvas', () => ({
  FlowCanvas: ({ model, onSelect }: { model: FlowModel; onSelect?: (id: string) => void }) =>
    onSelect ? (
      <>
        <button onClick={() => onSelect(model.nodes.at(-1)!.id)}>选择末节点</button>
        <button onClick={() => onSelect(model.nodes[0]!.id)}>选择首节点</button>
        <button onClick={() => onSelect(model.edges[1]!.id)}>选择连线</button>
      </>
    ) : (
      <span>已发布流程图</span>
    ),
}));

let client: QueryClient;
let root: Root;
let host: HTMLDivElement;
beforeEach(() => {
  installJsdomBrowserStubs();
  state.canSave = true;
  state.administrator = false;
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity, retry: false } } });
});
afterEach(() => {
  act(() => root.unmount());
  host.remove();
  client.clear();
  vi.resetAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
const permissionKey = ['current-user-permissions', designAccess.prefix];
function render(withScript = false, schemaVersion = 2, withRoute = false, hidden = false) {
  const { model } = newDraft();
  if (withRoute) {
    model.nodes[1]!.leaders = true;
    model.edges[1]!.label = '超过额度';
    model.edges[1]!.condition = {
      logic: 'AND',
      rules: [{ field: 'amount', operator: 'GT', value: '200' }],
    };
  }
  if (withScript) {
    const script = createNode('script', { x: 20, y: 20 });
    if (state.administrator) script.script = 'return 250;';
    model.nodes.push(script);
  }
  if (hidden) {
    model.nodes[1]!.leaders = true;
    model.variables = [{ key: 'approvalDays', name: '审批天数', type: 'NUMBER', source: 'days' }];
  }
  const detail = {
    boundBusiness: {
      key: 'leave',
      name: '请假申请',
      directoryHidden: hidden,
      conditionFields: hidden ? { days: 'NUMBER' } : withRoute ? { amount: 'NUMBER' } : {},
    },
    id: 'draft',
    code: 'leave',
    name: '请假',
    businessType: 'leave',
    version: 1,
    model: JSON.stringify({ ...model, schemaVersion }),
  };
  client.setQueryData(
    designKeys.businesses,
    hidden
      ? []
      : [
          {
            key: 'leave',
            name: '请假申请',
            conditionFields: withRoute ? { amount: 'NUMBER' } : {},
          },
        ],
  );
  client.setQueryData(designKeys.detail('draft'), detail);
  client.setQueryData(
    permissionKey,
    state.canSave ? ['*'] : [designAccess.permissions.detail, designAccess.permissions.publish],
  );
  client.setQueryData(designKeys.versions('draft'), [
    { ...detail, id: 'version', publishedVersion: 1 },
  ]);
  renderPage();
}

function renderPage(context?: Record<string, string>) {
  const creating = !!context?.application;
  act(() =>
    root.render(
      <ConfigProvider
        theme={{ zeroRuntime: true, token: { motion: false } }}
        button={{ autoInsertSpace: false }}
      >
        <QueryClientProvider client={client}>
          <App>
            <OperationConfirmProvider>
              <DesignEditPage
                appNumber="app"
                tabKey="tab"
                title="流程设计"
                componentKey="design"
                operationType={
                  creating
                    ? OperationType.ADDNEW
                    : state.canSave
                      ? OperationType.EDIT
                      : OperationType.VIEW
                }
                context={context}
                billId={creating ? undefined : 'draft'}
                active
              />
            </OperationConfirmProvider>
          </App>
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}
function command(name: string, parent: ParentNode = host) {
  return Array.from(parent.querySelectorAll('button')).find((item) => item.textContent === name)!;
}
it.each([true, false])('应用新建流程时全部单据仍限当前应用，首次保存归组 %s', async (assign) => {
  const context = { application: 'demo.office', workspaceGroupId: '9007199254740993' };
  client.setQueryData(permissionKey, ['*']);
  client.setQueryData(designKeys.businesses, [
    travel,
    { ...leave, featureKey: 'demo/office2/leave' },
  ]);
  state.post.mockResolvedValueOnce({
    data: { data: { pageNum: 1, pageSize: 20, total: 1, records: [travel] } },
  });
  renderPage(context);
  await act(async () =>
    host.querySelector<HTMLButtonElement>('[aria-label="选择业务单据"]')!.click(),
  );
  expect(state.post).toHaveBeenCalledWith(
    '/workflow/process/design/businessPage',
    expect.objectContaining({ businessTypes: [travel.key] }),
  );
  const selector = 'tr[data-row-key="' + travel.key + '"]';
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  await vi.waitFor(() => expect(document.querySelector(selector)).toBeTruthy());
  await act(async () => {
    document.querySelector(selector)!.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
  for (const [label, value] of [
    ['流程编码', 'travelFlow'],
    ['流程名称', '差旅流程'],
  ] as const) {
    const input = host.querySelector<HTMLInputElement>('input[aria-label="' + label + '"]')!;
    act(() => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
  }
  state.post.mockResolvedValueOnce({ data: { data: { id: '401' } } });
  const choice = host.querySelector<HTMLInputElement>('input[aria-label="归入所选分组"]')!;
  expect(choice.checked).toBe(true);
  if (!assign) act(() => choice.click());
  await act(async () => command('保存').click());
  expect(state.post).toHaveBeenCalledWith(
    '/workflow/process/design/save',
    expect.objectContaining({
      businessType: travel.key,
      workspaceGroupId: assign ? context.workspaceGroupId : undefined,
    }),
  );
});

it('流程编码和名称沿用保存接口的长度上限', () => {
  render();
  expect(host.querySelector('input[aria-label="流程编码"]')).toHaveProperty('maxLength', 80);
  expect(host.querySelector('input[aria-label="流程名称"]')).toHaveProperty('maxLength', 120);
});
it('已打开流程接收脚本节点定位，保留节点修改，普通激活不重放', () => {
  state.administrator = true;
  render(true);
  const detail = client.getQueryData<Definition>(designKeys.detail('draft'))!;
  const model = JSON.parse(detail.model) as FlowModel;
  const context = { bindingId: model.nodes.at(-1)!.id, revision: '1' };
  const name = () => host.querySelector<HTMLInputElement>('[aria-label="节点名称"]')!;
  renderPage(context);
  expect(name()?.value).toBe(model.nodes.at(-1)!.name);
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      name(),
      '草稿脚本',
    );
    name().dispatchEvent(new Event('input', { bubbles: true }));
  });
  act(() => command('选择首节点').click());
  renderPage(context);
  expect(name()?.value).toBe(model.nodes[0]!.name);
  renderPage({ ...context, revision: '2' });
  expect(name()?.value).toBe('草稿脚本');
});

it('编辑和保存后刷新转换服务版本，保留草稿并能区分发布时固定的旧版本', async () => {
  state.administrator = true;
  render();
  const key = designKeys.detail('draft');
  const original = client.getQueryData<Definition>(key)!;
  const graph = JSON.parse(original.model) as FlowModel;
  const node = { ...createNode('service', { x: 140, y: 100 }), service: 'leave:convert' };
  graph.nodes.push(node);
  const detail = (revision: string) => ({
    ...original,
    model: JSON.stringify(graph),
    boundBusiness: {
      ...original.boundBusiness!,
      services: [{ ...expenseService, key: node.service, owner: 'leave', revision }],
    },
  });
  const refresh = async (revision: string) =>
    act(async () => {
      client.setQueryData(key, detail(revision));
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  await refresh('1');
  act(() => command('选择末节点').click());
  expect(host.textContent).toContain('业务服务 · V1');
  const input = host.querySelector<HTMLInputElement>('[aria-label="节点名称"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      input,
      '自动转换',
    );
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await refresh('2');
  expect(host.textContent).toContain('业务服务 · V2');
  expect(input.value).toBe('自动转换');
  expect(host.textContent).toContain('有未保存的修改');
  state.post.mockImplementationOnce(async (_url, form: Definition) => ({
    data: { data: { ...detail('3'), model: form.model, version: 2 } },
  }));
  await act(async () => {
    command('保存').click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(host.textContent).toContain('业务服务 · V3');
  expect(host.textContent).not.toContain('有未保存的修改');
  graph.nodes[graph.nodes.length - 1] = { ...node, serviceRevision: '1' };
  client.setQueryData(designKeys.versions('draft'), [
    { ...original, id: 'release', publishedVersion: 1, model: JSON.stringify(graph) },
  ]);
  act(() => command('发布版本').click());
  expect(document.body.textContent).toContain('发布时服务版本 V1（当前 V3）');
});

it('目录隐藏后仍使用已绑定的单据字段校验已有流程', async () => {
  render(false, 2, false, true);
  expect(host.textContent).toContain('已有流程仍可维护');
  await act(async () => command('校验').click());
  expect(document.body.textContent).toContain('流程结构校验通过');
  expect(document.body.textContent).not.toContain('变量来源与类型不匹配');
  state.post.mockResolvedValueOnce({ data: { data: { nodeIds: [], edgeIds: [] } } });
  act(() => command('模拟测试').click());
  await act(async () => command('模拟路线', document.body).click());
  expect(state.post).toHaveBeenCalledWith(
    '/workflow/process/design/simulate',
    expect.objectContaining({ definitionId: 'draft', businessType: 'leave' }),
  );
});
it('连线条件弹窗独立编辑时固定原版本，后台刷新不能把输入拼到新版本', async () => {
  render(false, 2, true);
  act(() => command('选择连线').click());
  const condition = host.querySelector<HTMLInputElement>('[aria-label="条件规则"]')!;
  act(() => condition.click());
  const amount = document.body.querySelector<HTMLInputElement>('[placeholder="输入数值"]')!;
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(amount, '250');
    amount.dispatchEvent(new Event('input', { bubbles: true }));
  });
  const key = designKeys.detail('draft');
  const original = client.getQueryData<{ model: string }>(key)!;
  await act(async () => {
    client.setQueryData(key, {
      ...original,
      version: 2,
      model: original.model.replace('"value":"200"', '"value":"500"'),
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(amount.value).toBe('250');
  expect(document.body.querySelector('[role="dialog"]')?.textContent).toContain('已发生变化');
  expect(command('确定', document.body).disabled).toBe(true);
  act(() => command('取消', document.body).click());
  expect(condition.title).toContain('500');
  expect(host.textContent).not.toContain('有未保存的修改');
});
it('模拟成功退出连线模式，点击目标节点只显示属性', async () => {
  render(false, 2, true);
  act(() => command('选择首节点').click());
  act(() => command('连线').click());
  expect(command('取消连线').disabled).toBe(false);
  state.post.mockResolvedValueOnce({ data: { data: { nodeIds: ['start', 'end'], edgeIds: [] } } });
  act(() => command('模拟测试').click());
  await act(async () => {
    command('模拟路线', document.body).click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(command('取消连线')).toBeUndefined();
  act(() => command('选择末节点').click());
  expect(host.textContent).toContain('2 条连线');
  expect(host.textContent).not.toContain('有未保存的修改');
});
async function refreshModel() {
  const key = designKeys.detail('draft');
  const original = client.getQueryData<{ model: string }>(key)!;
  await act(async () => {
    client.setQueryData(key, {
      ...original,
      version: 2,
      model: original.model
        .replace('"value":"200"', '"value":"500"')
        .replace('return 250;', 'return 500;'),
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
it.each(['返回前', '返回后'])('模拟结果%s刷新同一连线条件，不在新图显示旧路线', async (timing) => {
  render(false, 2, true);
  let finish!: () => void;
  state.post.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = () => resolve({ data: { data: { nodeIds: ['start', 'end'], edgeIds: [] } } });
      }),
  );
  act(() => command('模拟测试').click());
  await act(async () => command('模拟路线', document.body).click());
  if (timing === '返回前') await refreshModel();
  await act(async () => {
    finish();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  if (timing === '返回后') {
    expect(command('清除模拟')).toBeDefined();
    await refreshModel();
  }
  expect(command('清除模拟')).toBeUndefined();
});
it('后台更换同一节点的脚本后，试算弹窗不能沿用旧脚本结果', async () => {
  state.administrator = true;
  render(true);
  await act(async () => command('选择末节点').click());
  act(() => command('脚本试算').click());
  state.post.mockResolvedValueOnce({ data: { data: { result: '250' } } });
  await act(async () => {
    command('开始试算', document.body).click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.querySelector('.sm-wf-trial-result')?.textContent).toBe('250');
  await refreshModel();
  expect(document.querySelector('.sm-wf-trial-result')).toBeNull();
  expect(document.body.textContent).toContain('流程设计已变化，请重新试算');
});
it('未知格式的草稿不能以空白设计覆盖或发布', () => {
  render(false, 3);
  expect(host.textContent).toContain('服务器响应格式异常');
  for (const name of ['保存', '发布']) {
    const action = command(name);
    expect(action.disabled).toBe(true);
    expect(action.closest('[hidden][inert]')).not.toBeNull();
    act(() => action.click());
  }
  expect(state.post).not.toHaveBeenCalled();
});
it('未知格式的发布版本不能用于载入草稿、比对或授权', () => {
  render();
  client.setQueryData(designKeys.versions('draft'), [
    {
      id: 'version',
      publishedVersion: 1,
      model: JSON.stringify({ ...newDraft().model, schemaVersion: 3 }),
      automationAuthorized: true,
    },
  ]);
  act(() => command('发布版本').click());
  expect(document.body.textContent).toContain('无法读取流程图，请核对流程版本');
  expect(document.body.textContent).not.toContain('载入草稿');
  expect(document.body.textContent).not.toContain('草稿相对该版本的变更');
  expect(document.body.textContent).not.toContain('收回授权');
});
it('已隐藏脚本的草稿和版本可查看，不能修改、校验、试算或覆盖草稿', () => {
  render(true);
  act(() => command('选择末节点').click());
  expect(host.textContent).toContain('受限脚本');
  expect(host.textContent).not.toContain('脚本试算');
  for (const name of ['校验', '保存', '模拟测试', '发布'])
    expect(command(name).disabled).toBe(true);
  act(() => command('发布版本').click());
  expect(document.body.textContent).toContain('已发布流程图');
  expect(document.body.textContent).not.toContain('载入草稿');
});
it('只具备查看与发布权限也能发布已保存的普通流程', () => {
  state.canSave = false;
  render();
  expect(command('保存')).toBeUndefined();
  expect(command('发布').disabled).toBe(false);
});
it.each(['业务服务', '变量通知'])('非管理员对含%s的设计仅可查看', async (kind) => {
  render();
  const key = designKeys.detail('draft');
  const original = client.getQueryData<{ model: string }>(key)!;
  const model = JSON.parse(original.model) as FlowModel;
  if (kind === '业务服务') model.nodes.push(createNode('service', { x: 80, y: 220 }));
  else model.nodes[1]!.enterMessageTemplate = true;
  await act(async () => {
    client.setQueryData(key, { ...original, model: JSON.stringify(model) });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  for (const name of ['校验', '保存', '模拟测试', '发布'])
    expect(command(name).disabled).toBe(true);
  expect(command('发布版本').disabled).toBe(false);
});
it('模拟期间收回详情权限，再授权不重开原模拟', async () => {
  render(false, 2, true);
  act(() => command('模拟测试').click());
  expect(command('模拟路线', document.body)).toBeDefined();
  const grant = async (grants: string[]) =>
    act(async () => {
      client.setQueryData(permissionKey, grants);
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  await grant([designAccess.permissions.save]);
  expect(host.textContent).toContain('无权打开流程设计');
  expect(command('模拟路线', document.body)).toBeUndefined();
  await grant(['*']);
  expect(command('模拟路线', document.body)).toBeUndefined();
});
it('权限刷新失败可独立重试，保留未保存的节点和原草稿版本', async () => {
  render();
  act(() => command('条件网关').click());
  expect(host.textContent).toContain('4 个节点');
  state.post
    .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '连接异常' }))
    .mockResolvedValueOnce({ data: { data: ['*'] } });
  await act(async () => {
    await client.invalidateQueries({ queryKey: permissionKey });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(host.textContent).toContain('未能连接到服务器');
  expect(command('保存')).toBeUndefined();
  await act(async () => {
    command('重试').click();
    // 等待权限请求完成，再等待 Query 通知两个权限订阅者（页面和命令栏）。
    await vi.waitFor(() => expect(client.getQueryState(permissionKey)?.status).toBe('success'));
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(command('保存').disabled).toBe(false);
  expect(host.textContent).toContain('有未保存的修改');
  expect(host.textContent).toContain('4 个节点');
  expect(state.post.mock.calls.map(([url]) => url)).toEqual([
    '/sys/base/user/permissions',
    '/sys/base/user/permissions',
  ]);
});
it('版本被拒后撤掉旧图、载入命令与授权信息，拒绝显示响应正文', async () => {
  render();
  act(() => command('发布版本').click());
  expect(document.body.textContent).toContain('已发布流程图');
  state.post.mockRejectedValueOnce(
    new ApiError({ source: 'HTTP', httpStatus: 403, message: '内部信息' }),
  );
  await act(async () => {
    await client.invalidateQueries({ queryKey: designKeys.versions('draft') });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(document.body.textContent).toContain('HTTP 403');
  expect(document.body.textContent).not.toContain('内部信息');
  expect(document.body.textContent).not.toContain('已发布流程图');
  expect(document.body.textContent).not.toContain('载入草稿');
});
it('画布的撤销、重做和删除仅响应设计区快捷键，输入时保留浏览器操作', () => {
  render();
  const surface = host.querySelector<HTMLElement>('.sm-wf-designer')!;
  function press(target: Element, key: string, ctrlKey = false) {
    const event = new KeyboardEvent('keydown', { key, ctrlKey, bubbles: true, cancelable: true });
    act(() => {
      target.dispatchEvent(event);
    });
    return event.defaultPrevented;
  }
  act(() => command('条件网关').click());
  const input = host.querySelector<HTMLInputElement>('.sm-wf-properties input')!;
  expect(press(input, 'Delete')).toBe(false);
  expect(press(input, 'z', true)).toBe(false);
  expect(host.textContent).toContain('4 个节点');
  expect(press(surface, 'z', true)).toBe(true);
  expect(host.textContent).toContain('3 个节点');
  expect(press(surface, 'Y', true)).toBe(true);
  expect(host.textContent).toContain('4 个节点');
  act(() => command('选择末节点').click());
  expect(press(surface, 'Delete')).toBe(true);
  expect(document.body.textContent).toContain('删除节点？');
  expect(host.textContent).toContain('4 个节点');
  const remove = document.body.querySelector<HTMLButtonElement>(
    '[role="dialog"] .ant-btn-dangerous',
  )!;
  act(() => remove.click());
  expect(host.textContent).toContain('3 个节点');
  expect(press(document.body, 'z', true)).toBe(true);
  expect(host.textContent).toContain('4 个节点');
});
