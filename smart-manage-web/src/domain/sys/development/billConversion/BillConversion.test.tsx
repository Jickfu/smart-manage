// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { chooseJsonFile } from '@/test/chooseJsonFile';
import * as fileDownload from '../delivery/designFile';
import { OperationConfirmProvider } from '@/domain/common/component/OperationConfirmProvider';
import { OperationType } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { billObjectAccess } from '../billObject/permissions';
import { appWorkspaceAccess } from '../appWorkspace/permissions';
import { formulaKeys } from '../formula/useFunctions';
import { billObjectKeys } from '../billObject/queryKeys';
import type { BillObjectDetail, BillObjectField, BillObjectSummary } from '../billObject/types';
import { billQueryKeys } from '../billRuntime/queryKeys';
import type { PublishedBill } from '../billRuntime/types';
import { billConversionApi } from './api';
import BillConversionEditPage from './BillConversionEditPage';
import BillConversionListPage from './BillConversionListPage';
import CandidateBill from './CandidateBill';
import ConstantInput from './ConstantInput';
import FilterSettings from './FilterSettings';
import ValueEditor from './ValueEditor';
import { sourceRows } from './mappingModel';
import { billConversionAccess } from './permissions';
import PluginSettings from './PluginSettings';
import { billConversionKeys } from './queryKeys';
import { dependencyState, routeTree } from './routes';
import RuleSettings from './RuleSettings';
import { designFor, schemaChanges } from './ruleVersion';
import SimulationDialog from './SimulationDialog';
import type { PluginSpec, Rule, RuleDetail, Simulation } from './types';

const field: BillObjectField = {
  id: 'subject-id',
  key: 'title',
  name: '事由',
  type: 'TEXT',
  required: true,
  writable: true,
  defaulted: false,
  target: null,
  category: null,
  referenceProperties: [],
  options: [],
  maxLength: 120,
  precision: null,
  scale: null,
};
const source: BillObjectSummary & BillObjectDetail = {
  domain: 'demo',
  domainName: '演示领域',
  app: 'office',
  appName: '办公管理',
  objectKey: 'demo.office.trip',
  name: '出差申请',
  definitionSource: 'METADATA',
  version: 1,
  operations: ['READ', 'QUERY'],
  fields: [field],
  entries: [],
};
const target: typeof source = {
  ...source,
  objectKey: 'demo.office.expense',
  name: '报销单',
  operations: ['CREATE_DRAFT', 'PREPARE_DRAFT'],
  fields: [field, { ...field, id: 'readonly', key: 'summary', name: '合计', writable: false }],
};
const design = designFor(source, target);
const existing: RuleDetail = {
  id: '10',
  number: 'trip_expense',
  name: '报销规则',
  sourceKey: source.objectKey,
  targetKey: target.objectKey,
  version: 3,
  publishedVersion: 1,
  changed: true,
  sourceVersion: 1,
  targetVersion: 1,
  sourceSnapshot: source,
  targetSnapshot: target,
  rule: design.rule,
};
const simulation: Simulation = {
  status: 'PASSED',
  issues: [],
  skipped: [],
  traces: [],
  bizDate: '2026-12-01',
  head: { values: { title: '调研项目' }, references: {} },
  entries: {},
};
const app = {
  appNumber: 'development',
  tabKey: 'editor',
  title: '单据转换',
  componentKey: componentKeys.billConversionEdit,
  active: true,
};

let client: QueryClient;
let root: Root;
let host: HTMLDivElement;
beforeEach(() => {
  installJsdomBrowserStubs();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  useUserStore.getState().setUserInfo({
    id: '1',
    username: 'admin',
    name: '管理员',
    administrator: true,
    currentOrgId: 'org',
    themeColor: '',
    assignments: [],
    avatar: '',
  });
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  for (const access of [billConversionAccess, billObjectAccess, appWorkspaceAccess])
    client.setQueryData(['current-user-permissions', access.prefix], ['*']);
  client.setQueryData(billObjectKeys.lists(), [
    source,
    target,
    { ...target, name: '仅可创建', objectKey: 'demo.office.other', operations: ['CREATE_DRAFT'] },
  ]);
  for (const item of [source, target])
    client.setQueryData(billObjectKeys.detail(item.objectKey, item.version), item);
  client.setQueryData(billConversionKeys.catalog(), []);
  client.setQueryData(billConversionKeys.detail(existing.id), existing);
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});
const render = (component: ReactNode) =>
  act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <App>
            <OperationConfirmProvider>{component}</OperationConfirmProvider>
          </App>
        </ConfigProvider>
      </QueryClientProvider>,
    ),
  );
const button = (text: string) =>
  [...document.querySelectorAll('button')].find(
    (element) => element.textContent?.replaceAll(' ', '') === text,
  )!;
const click = (element: HTMLElement) => act(async () => element.click());
async function settle() {
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}
const named = (selector: string, name: string) =>
  [...host.querySelectorAll<HTMLElement>(selector)].find(
    (element) => element.textContent === name,
  )!;
const sourceBill = {
  id: '9007199254740993',
  version: 4,
  number: 'TEST-001',
  bizDate: '2026-12-01',
  billStatus: 'A',
};
async function typeText(input: HTMLInputElement, name: string) {
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, name);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  return input;
}
const changeName = (name: string) =>
  typeText(host.querySelector<HTMLInputElement>('input[id$="_name"]')!, name);
async function selectRow(label: string, id: string, excluded?: string) {
  await click(document.querySelector<HTMLButtonElement>('[aria-label="' + label + '"]')!);
  await settle();
  const selector = '[data-row-key="' + id + '"]';
  await vi.waitFor(() => expect(document.querySelector(selector)).not.toBeNull());
  const row = document.querySelector(selector)!;
  if (excluded) expect(row.closest('[role=dialog]')?.textContent).not.toContain(excluded);
  await act(async () => {
    row.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }));
  });
}

it('列表按领域和应用筛选路线，撤销管理员身份时移除已缓存规则', async () => {
  const list = vi.spyOn(billConversionApi, 'listPage').mockResolvedValue({
    records: [existing],
    routes: [{ sourceKey: source.objectKey, targetKey: target.objectKey }],
    total: 1,
    pageNum: 1,
    pageSize: 20,
  });
  await render(<BillConversionListPage {...app} componentKey={componentKeys.billConversion} />);
  await settle();
  await vi.waitFor(() => expect(host.textContent).toContain(existing.number));
  const node = (name: string) =>
    [...host.querySelectorAll<HTMLElement>('.sm-list-tree-content span')].find(
      (item) => item.textContent === name && !item.children.length,
    )!;
  await click(node(source.domainName));
  await click(node(source.appName));
  expect(list.mock.calls.at(-1)?.[0]).toMatchObject({ domain: source.domain, app: source.app });
  await act(async () =>
    useUserStore
      .getState()
      .setUserInfo({ ...useUserStore.getState().userInfo!, administrator: false }),
  );
  expect(host.textContent).not.toContain(existing.number);
});

it('未保存修改禁止发布，保存成功后只发布返回的最新版本', async () => {
  const saved = { ...existing, name: '出差费用转换', version: 4 };
  const published = { ...saved, version: 5, publishedVersion: 2, changed: false };
  const save = vi.spyOn(billConversionApi, 'save').mockResolvedValue(saved);
  const publish = vi.spyOn(billConversionApi, 'publish').mockResolvedValue(published);
  vi.spyOn(billConversionApi, 'detail').mockResolvedValueOnce(saved).mockResolvedValue(published);
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  await changeName(saved.name);
  expect(button('发布').disabled).toBe(true);
  await click(button('保存'));
  await vi.waitFor(() => expect(button('发布').disabled).toBe(false));
  expect(save.mock.calls[0]?.[0]).toEqual({
    name: saved.name,
    id: existing.id,
    number: existing.number,
    version: existing.version,
    rule: existing.rule,
  });
  await click(button('发布'));
  await click(
    document.querySelector<HTMLButtonElement>(
      '[role="dialog"] .sm-app-modal-footer-content button:last-child',
    )!,
  );
  await vi.waitFor(() => expect(host.textContent).toContain('已发布 V2'));
  expect(publish.mock.calls[0]?.[0]).toEqual({ id: existing.id, version: saved.version });
  expect(button('发布').disabled).toBe(true);
});

it.each([true, false])(
  '开发工作台按应用限定源单，预填已选单据，首次保存归组 %s',
  async (assign) => {
    const workspaceGroupId = '9007199254740993';
    const foreign = {
      ...source,
      name: '其他应用单据',
      objectKey: 'demo.other.travel',
      app: 'other',
    };
    client.setQueryData(billObjectKeys.lists(), [source, target, foreign]);
    const save = vi.spyOn(billConversionApi, 'save').mockResolvedValue(existing);
    await render(
      <BillConversionEditPage
        {...app}
        operationType={OperationType.ADDNEW}
        context={{ application: 'demo.office', workspaceGroupId, sourceKey: source.objectKey }}
      />,
    );
    expect(host.querySelector<HTMLInputElement>('input[placeholder="选择源单据"]')?.value).toBe(
      source.name,
    );
    await selectRow('选择源单据', source.objectKey, foreign.name);
    await selectRow('选择目标单据', target.objectKey);
    await typeText(host.querySelector<HTMLInputElement>('input[id$="_number"]')!, existing.number);
    await changeName(existing.name);
    const choice = host.querySelector<HTMLInputElement>('input[aria-label="归入所选分组"]')!;
    expect(choice.checked).toBe(true);
    if (!assign) await click(choice);
    await click(button('保存'));
    await vi.waitFor(() =>
      expect(save.mock.calls[0]?.[0]).toMatchObject({
        workspaceGroupId: assign ? workspaceGroupId : undefined,
        rule: design.rule,
      }),
    );
  },
);

it('转换文件按原文核对，取消保留输入，确认后只载入新增页，导出不含本地快照', async () => {
  const file = { number: existing.number, name: existing.name, rule: design.rule };
  const raw = JSON.stringify(file, null, 2);
  const check = vi
    .spyOn(billConversionApi, 'validateFile')
    .mockResolvedValue({ ...file, source, target });
  const save = vi.spyOn(billConversionApi, 'save');
  const download = vi.spyOn(fileDownload, 'downloadDesignFile').mockImplementation(() => {});
  await render(<BillConversionEditPage {...app} operationType={OperationType.ADDNEW} />);
  const name = await changeName('当前内容');
  await chooseJsonFile(host, raw);
  expect(check).toHaveBeenCalledWith(raw);
  await click(button('取消'));
  expect(name.value).toBe('当前内容');
  await chooseJsonFile(host, raw);
  await click(button('载入规则'));
  await settle();
  expect(name.value).toBe(existing.name);
  expect(button('试算').disabled).toBe(false);
  expect(button('发布').disabled).toBe(true);
  await click(button('导出'));
  await settle();
  expect(download).toHaveBeenCalledWith(
    raw,
    existing.number + '.conversion.json',
    expect.any(Function),
  );
  expect(save).not.toHaveBeenCalled();
});

it.each(['permission', 'version'])(
  '确认载入前重新核对当前权限和对象版本，保留原内容 %s',
  async (changed) => {
    const file = { number: existing.number, name: existing.name, ...design };
    vi.spyOn(billConversionApi, 'validateFile').mockResolvedValue(file);
    await render(<BillConversionEditPage {...app} operationType={OperationType.ADDNEW} />);
    const name = await changeName('原输入');
    await chooseJsonFile(host, JSON.stringify(file));
    await act(async () => {
      if (changed === 'permission') {
        client.setQueryData(
          ['current-user-permissions', billConversionAccess.prefix],
          Object.values(billConversionAccess.permissions).filter(
            (item) => item !== billConversionAccess.permissions.validate,
          ),
        );
      } else {
        client.setQueryData(billObjectKeys.lists(), [source, { ...target, version: 2 }]);
      }
    });
    await settle();
    await click(button('载入规则'));
    await settle();
    expect(name.value).toBe('原输入');
    expect(button('试算').disabled).toBe(true);
  },
);

it('已保存的转换规则不提供文件覆盖入口，校验权限撤回后不再提供导出', async () => {
  const page = (
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />
  );
  await render(page);
  expect(button('导入')).toBeUndefined();
  expect(button('导出')).toBeDefined();
  await act(async () => {
    client.setQueryData(
      ['current-user-permissions', billConversionAccess.prefix],
      Object.values(billConversionAccess.permissions).filter(
        (item) => item !== billConversionAccess.permissions.validate,
      ),
    );
  });
  await settle();
  expect(button('导出')).toBeUndefined();
});

it('新建时按操作能力挑选两端，未保存的配置也能校验和试算', async () => {
  const validate = vi.spyOn(billConversionApi, 'validate').mockResolvedValue([]);
  await render(<BillConversionEditPage {...app} operationType={OperationType.ADDNEW} />);
  expect(button('试算').disabled).toBe(true);
  await selectRow('选择源单据', source.objectKey, target.name);
  await selectRow('选择目标单据', target.objectKey, '仅可创建');
  expect(button('发布').disabled).toBe(true);
  expect(button('试算').disabled).toBe(false);
  await click(button('校验'));
  expect(validate.mock.calls[0]?.[0]).toEqual(design.rule);
  await click(button('试算'));
  expect(document.body.textContent).toContain('转换试算');
});

it('编辑期间刷新到其他人的新版本时保留本地字段，禁止继续保存、试算及发布', async () => {
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  const name = await changeName('本地草稿');
  await act(async () => {
    client.setQueryData(billConversionKeys.detail(existing.id), {
      ...existing,
      version: 4,
      name: '另一份草稿',
    });
  });
  await settle();
  await vi.waitFor(() => expect(host.textContent).toContain('已发生变化'));
  expect(name.value).toBe('本地草稿');
  for (const command of ['保存', '试算', '发布']) expect(button(command).disabled).toBe(true);
});

it('重选单据须确认，取消保留配置，确认后仍保留规则名称', async () => {
  await render(<BillConversionEditPage {...app} operationType={OperationType.ADDNEW} />);
  const name = await changeName('新建草稿');
  await selectRow('选择源单据', source.objectKey);
  await selectRow('选择目标单据', target.objectKey);
  const sourceButton = () => host.querySelector<HTMLButtonElement>('[aria-label="选择源单据"]')!;
  expect(sourceButton().disabled).toBe(true);
  await click(button('重选单据'));
  await click(button('取消'));
  expect(button('试算').disabled).toBe(false);
  await click(button('重选单据'));
  await click(button('重新选择'));
  expect(button('试算').disabled).toBe(true);
  expect(sourceButton().disabled).toBe(false);
  expect(name.value).toBe('新建草稿');
});

it('校验定位清除当前筛选，修正问题时保留输入焦点和正在编辑的控件', async () => {
  const mapping = {
    target: { scope: 'head', fieldId: field.id },
    onNull: 'ERROR',
    value: { kind: 'LITERAL', literal: '旧值' },
  };
  client.setQueryData(billConversionKeys.detail(existing.id), {
    ...existing,
    rule: { ...existing.rule, mappings: [mapping] },
  });
  vi.spyOn(billConversionApi, 'validate').mockResolvedValue([
    { ...mapping.target, message: '请修改事由' },
  ]);
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  const search = host.querySelector<HTMLInputElement>('input[placeholder="搜索目标名称或标识"]')!;
  const literal = () => host.querySelector<HTMLInputElement>('input[placeholder="输入固定值"]');
  await typeText(search, '不匹配');
  expect(literal()).toBeNull();
  await click(button('校验'));
  await vi.waitFor(() => expect(literal()?.disabled).toBe(false));
  expect(search.value).toBe('');
  const input = literal()!;
  await act(async () => input.focus());
  await typeText(input, '修正');
  expect(literal()).toBe(input);
  expect(document.activeElement).toBe(input);
  expect(host.textContent).not.toContain('请修改事由');
  expect(button('发布').disabled).toBe(true);
});

it('只看待处理时保留待填写的取值和当前输入，重新筛选才隐藏已修正行', async () => {
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  const pending = named('label', '只看待处理').querySelector('input')!;
  const literal = () => host.querySelector<HTMLInputElement>('input[placeholder="输入固定值"]');
  await click(pending);
  await act(async () => {
    host
      .querySelector('tr[data-row-key="' + field.id + '"] [aria-label="取值方式"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('[title="固定值"]')!);
  expect(literal()).not.toBeNull();
  await click(pending);
  await click(pending);
  const input = literal()!;
  await act(async () => input.focus());
  await typeText(input, '申');
  await typeText(input, '申请');
  expect(literal()).toBe(input);
  expect(document.activeElement).toBe(input);
  await click(pending);
  await click(pending);
  expect(literal()).toBeNull();
});

it('已选固定资料被拒后隐藏旧名称，重试成功再回显，切换组织撤销未确认的选择', async () => {
  const scope = { ...design.rule.target, expectedOrgId: 'org', scope: 'head', fieldId: 'city' };
  const option = { id: '101', name: '原资料名称' };
  const page = vi
    .spyOn(billConversionApi, 'constantPage')
    .mockResolvedValueOnce({ total: 1, records: [option] })
    .mockRejectedValueOnce(new ApiError({ source: 'HTTP', httpStatus: 403, message: '无权访问' }))
    .mockResolvedValue({ total: 1, records: [{ ...option, name: '重新授权名称' }] });
  const change = vi.fn();
  const input = (expectedOrgId: string) => (
    <ConstantInput
      spec={{ type: 'MULTI_REFERENCE', name: '城市', target: 'BASIC' }}
      scope={{ ...scope, expectedOrgId }}
      value={[option.id]}
      disabled={false}
      onChange={change}
    />
  );
  const display = () => host.querySelector('input')!.value;
  await render(input('org'));
  await settle();
  expect(display()).toBe(option.name);
  await act(async () => {
    await client.invalidateQueries({ queryKey: billConversionKeys.all });
  });
  await settle();
  expect(display()).toBe('不可用');
  await click(button('重试'));
  await settle();
  expect(display()).toBe('重新授权名称');
  await click(host.querySelector<HTMLButtonElement>('[aria-label="选择城市"]')!);
  await settle();
  expect(document.querySelector('[role=dialog]')).not.toBeNull();
  await render(input('other'));
  await settle();
  expect(document.querySelector('[role=dialog]')).toBeNull();
  expect(page.mock.calls.at(-1)?.[0]).toMatchObject({ expectedOrgId: 'other', ids: [option.id] });
  expect(change).not.toHaveBeenCalled();
});

it('多选资料固定值超过 100 项时保留弹框，取消多选的一项后可确认原有选择', async () => {
  const ids = Array.from({ length: 100 }, (_, index) => String(index + 1));
  vi.spyOn(billConversionApi, 'constantPage').mockImplementation(async ({ ids: selected }) => {
    const records = (selected ?? ['101']).map((id) => ({ id, name: '城市' + id }));
    return { total: records.length, records };
  });
  const change = vi.fn();
  await render(
    <ConstantInput
      spec={{ type: 'MULTI_REFERENCE', name: '城市', target: 'BASIC' }}
      scope={{ ...design.rule.target, expectedOrgId: 'org', scope: 'head', fieldId: 'city' }}
      value={ids}
      disabled={false}
      onChange={change}
    />,
  );
  await settle();
  await click(host.querySelector<HTMLButtonElement>('[aria-label="选择城市"]')!);
  await settle();
  const extra = () => document.querySelector<HTMLElement>('[data-row-key="101"]')!;
  await click(extra());
  await click(button('确定'));
  expect(change).not.toHaveBeenCalled();
  expect(document.body.textContent).toContain('固定值最多选择 100 项，当前已选 101 项');
  await click(extra());
  await click(button('确定'));
  expect(change).toHaveBeenCalledWith(ids);
  expect(document.querySelector('[role=dialog]')).toBeNull();
});

it('多选枚举固定值达到 100 项时不能再追加', async () => {
  const ids = Array.from({ length: 100 }, (_, index) => String(index + 1));
  const options = ['101', ...ids].map((value) => ({
    value,
    label: '类别' + value,
    disabled: false,
  }));
  const change = vi.fn();
  await render(
    <ConstantInput
      spec={{ type: 'MULTI_ENUM', options }}
      value={ids}
      disabled={false}
      onChange={change}
    />,
  );
  await act(async () => {
    host
      .querySelector('[role=combobox]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('[title="类别101"]')!);
  expect(change).not.toHaveBeenCalled();
});

it('再次确认条件中的相同来源保留比较方式和固定值，改选其他字段才重置', async () => {
  const onChange = vi.fn();
  await render(
    <FilterSettings
      rows={sourceRows(source)}
      disabled={false}
      onChange={onChange}
      value={{
        logic: 'ALL',
        conditions: [
          {
            left: { kind: 'FIELD', scope: 'head', fieldId: field.id },
            operator: 'CONTAINS',
            right: '调研',
          },
        ],
      }}
    />,
  );
  await selectRow('选择来源字段', 'head.' + field.id);
  expect(onChange).not.toHaveBeenCalled();
  await selectRow('选择来源字段', 'header.number');
  expect(onChange).toHaveBeenCalledWith({
    logic: 'ALL',
    conditions: [{ left: { kind: 'HEADER', key: 'number' }, operator: 'EQ' }],
  });
});

it('切换实体后仍可撤销自动匹配，只移除本次匹配后未被修改的行', async () => {
  const place = { ...field, id: 'city', key: 'city', name: '城市' };
  client.setQueryData(billConversionKeys.detail(existing.id), {
    ...existing,
    sourceSnapshot: { ...source, fields: [field, place] },
    targetSnapshot: { ...target, fields: [field, place] },
  });
  const validate = vi.spyOn(billConversionApi, 'validate').mockResolvedValue([]);
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  await click(button('自动匹配（2）'));
  await click(button('应用所选（2）'));
  await selectRow('选择来源字段', 'header.number');
  await click(named('span', '系统维护项'));
  expect(host.textContent).toContain('按当前身份核验');
  await click(named('span', '单据头'));
  await click(button('撤销本次匹配'));
  await click(button('校验'));
  expect(validate.mock.calls[0]?.[0].mappings).toEqual([
    {
      target: { scope: 'head', fieldId: field.id },
      onNull: 'ERROR',
      value: { kind: 'HEADER', key: 'number' },
    },
  ]);
});

it('删除中间的临时试算项后再添加，默认名称不重复', async () => {
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  await click(named('[role=tab]', '临时试算项'));
  await click(button('添加试算项'));
  await click(button('添加试算项'));
  await click(button('移除'));
  await click(button('添加试算项'));
  const names = [...host.querySelectorAll('input')]
    .map((item) => item.value)
    .filter((value) => value.startsWith('试算项'));
  expect(names).toEqual(['试算项2', '试算项1']);
});

it('数量控制引用既有映射，重绑失效时明确提示，关闭重复下推保留映射并确认清除数量控制', async () => {
  const quantity = {
    ...field,
    id: 'quantity-id',
    key: 'quantity',
    name: '申请数量',
    type: 'DECIMAL',
    scale: 6,
    precision: 19,
  };
  const purchased = {
    ...quantity,
    id: 'ordered-id',
    key: 'ordered',
    name: '采购数量',
    precision: 18,
  };
  const from = {
    ...source,
    entries: [{ id: 'source-lines', key: 'items', name: '申请行', fields: [quantity] }],
  };
  const to = {
    ...target,
    entries: [{ id: 'target-lines', key: 'orders', name: '采购行', fields: [purchased] }],
  };
  const value: Rule = {
    ...designFor(from, to).rule,
    allowRepeat: true,
    entries: [{ mode: 'EACH', sourceEntryId: 'source-lines', targetEntryId: 'target-lines' }],
    mappings: [
      {
        target: { scope: 'target-lines', fieldId: purchased.id },
        value: { kind: 'FIELD', scope: 'source-lines', fieldId: quantity.id },
        onNull: 'ERROR',
      },
    ],
  };
  const onChange = vi.fn<(next: Rule) => void>();
  const props = {
    expectedOrgId: 'org',
    source: from,
    target: to,
    value,
    issues: [],
    catalog: [],
    probes: [],
    onChange,
    onProbesChange: vi.fn(),
    disabled: false,
  };
  await render(<RuleSettings {...props} />);
  await click(named('[role=tab]', '实体关联'));
  await act(async () => {
    host
      .querySelector('[aria-label="分次下推数量映射"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  await click(document.querySelector<HTMLElement>('[title^="申请数量（quantity）"]')!);
  const selected = onChange.mock.calls[0]![0];
  expect(selected.entries[0]).toMatchObject({
    sourceQuantityFieldId: quantity.id,
    targetQuantityFieldId: purchased.id,
  });
  expect(selected.mappings).toEqual(value.mappings);
  const changed = {
    ...to,
    version: 2,
    entries: [{ ...to.entries[0]!, fields: [{ ...purchased, id: 'new-id' }] }],
  };
  const upgraded = designFor(from, changed, selected);
  await render(<RuleSettings {...props} target={changed} value={upgraded.rule} />);
  expect(host.textContent).toContain('原数量映射已失效');
  await render(<RuleSettings {...props} value={selected} />);
  await click(named('[role=tab]', '下推与反写'));
  await click(host.querySelector<HTMLElement>('[aria-label="允许重复下推"]')!);
  expect(onChange).toHaveBeenCalledTimes(1);
  await click(button('确认关闭'));
  expect(onChange).toHaveBeenLastCalledWith({ ...value, allowRepeat: false });
});

it('重复下推默认关闭，累计反写只选择可用的源单字段与同类型同精度范围的目标单头', async () => {
  const decimal = {
    ...field,
    id: 'total',
    key: 'total',
    name: '已报销金额',
    type: 'DECIMAL',
    scale: 2,
    precision: 16,
    writable: false,
    accumulator: true,
  };
  const sum = { ...decimal, id: 'actual', key: 'actual', name: '费用合计', accumulator: false };
  const from: typeof source = {
    ...source,
    operations: [...source.operations, 'WORKFLOW'],
    fields: [decimal],
  };
  const to = {
    ...target,
    fields: [
      sum,
      { ...sum, name: '高精度', id: 'precise', scale: 4 },
      { ...sum, name: '整数', id: 'count', type: 'INTEGER', scale: null },
      { ...sum, name: '另一累计项', id: 'other', accumulator: true },
    ],
  };
  const validate = vi
    .spyOn(billConversionApi, 'validate')
    .mockResolvedValue([{ scope: 'writeback', fieldId: decimal.id, message: '请选择取值字段' }]);
  client.setQueryData(billConversionKeys.detail(existing.id), {
    ...existing,
    sourceSnapshot: from,
    targetSnapshot: to,
    rule: designFor(from, to).rule,
  });
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  await click(named('[role=tab]', '下推与反写'));
  expect(host.textContent).toContain('每个审批轮次只生成一次报销单');
  const toggle = host.querySelector<HTMLElement>('[aria-label="允许重复下推"]')!;
  expect(toggle.getAttribute('aria-checked')).toBe('false');
  await click(toggle);
  expect(button('发布').disabled).toBe(true);
  async function openOptions(label: string) {
    await act(async () => {
      host
        .querySelector('[aria-label="' + label + '"]')!
        .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
  }
  await openOptions('添加源单累计字段');
  await click(document.querySelector<HTMLElement>('[title^="已报销金额"]')!);
  expect(host.textContent).toContain('已添加全部可用字段');
  await click(named('[role=tab]', '字段映射'));
  await click(button('校验'));
  await vi.waitFor(() =>
    expect(document.activeElement?.closest('tr')?.classList.contains('sm-conversion-focused')).toBe(
      true,
    ),
  );
  expect(host.textContent).toContain('累计反写 · 已报销金额');
  await openOptions('目标单取值字段');
  for (const title of ['高精度', '整数', '另一累计项'])
    expect(document.querySelector('[title^="' + title + '（"]')).toBeNull();
  await click(document.querySelector<HTMLElement>('[title^="费用合计（"]')!);
  expect(host.textContent).not.toContain('请选择取值字段');
  await click(button('校验'));
  expect(validate.mock.calls.at(-1)?.[0]).toMatchObject({
    allowRepeat: true,
    writebacks: [{ sourceFieldId: 'total', targetFieldId: 'actual' }],
  });
  await click(button('移除'));
  expect(host.textContent).not.toContain('已添加全部可用字段');
});

it('注册三参数函数后按目录生成字段取值控件，同时支持条件比较', async () => {
  const selected = {
    key: 'provider.total.v1',
    name: '计价',
    group: '金额',
    kind: 'JAVA',
    returnType: 'DECIMAL',
    parameters: [
      { key: 'quantity', name: '数量', type: 'DECIMAL' },
      { key: 'price', name: '单价', type: 'DECIMAL' },
      { key: 'scale', name: '精度', type: 'INTEGER' },
    ],
  };
  client.setQueryData(formulaKeys.catalog, [selected]);
  const onChange = vi.fn();
  const left = {
    kind: 'FUNCTION' as const,
    key: selected.key,
    arguments: ['3', '2.01', '2'].map((literal) => ({ kind: 'LITERAL' as const, literal })),
  };
  await render(
    <ValueEditor
      rows={sourceRows(source)}
      spec={{ type: 'DECIMAL' }}
      value={left}
      disabled={false}
      onChange={onChange}
    />,
  );
  await click(button('计价'));
  const dialog = document.querySelector('[role=dialog]')!;
  expect(dialog.textContent).toContain('精度 · 整数');
  const input = dialog.querySelector<HTMLInputElement>('input[placeholder="输入整数"]')!;
  await typeText(input, '1');
  await click(button('确定'));
  expect(onChange).toHaveBeenCalledWith({
    ...left,
    arguments: [...left.arguments.slice(0, 2), { kind: 'LITERAL', literal: '1' }],
  });
  await render(
    <FilterSettings
      rows={sourceRows(source)}
      value={{ logic: 'ALL', conditions: [{ left, operator: 'GT', right: '10' }] }}
      disabled={false}
      onChange={onChange}
    />,
  );
  expect(button('计价')).toBeDefined();
  expect(host.querySelector<HTMLInputElement>('input[placeholder="输入十进制数"]')?.value).toBe(
    '10',
  );
});

it('只读规则可以展开函数核对参数并关闭，不能修改或确认写回', async () => {
  client.setQueryData(formulaKeys.catalog, [
    {
      key: 'concat.v1',
      name: '文本拼接',
      group: '文本',
      kind: 'BUILTIN',
      returnType: 'TEXT',
      parameters: [
        { key: 'prefix', name: '前段文字', type: 'TEXT' },
        { key: 'suffix', name: '后段文字', type: 'TEXT' },
      ],
    },
  ]);
  client.setQueryData(billConversionKeys.detail(existing.id), {
    ...existing,
    rule: {
      ...existing.rule,
      mappings: [
        {
          target: { scope: 'head', fieldId: field.id },
          onNull: 'ERROR',
          value: {
            kind: 'FUNCTION',
            key: 'concat.v1',
            arguments: [
              { kind: 'LITERAL', literal: '申请事由' },
              { kind: 'FIELD', scope: 'head', fieldId: field.id },
            ],
          },
        },
      ],
    },
  });
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.VIEW} />,
  );
  await click(button('文本拼接'));
  const literal = document.querySelector<HTMLInputElement>(
    '[role=dialog] input[placeholder="输入固定值"]',
  );
  expect(literal?.value).toBe('申请事由');
  expect(literal?.disabled).toBe(true);
  expect(button('确定')).toBeUndefined();
  await click(button('关闭'));
  expect(document.querySelector('[role=dialog]')).toBeNull();
});

it('对象重绑保留失效反写标识，代码单据不能新增反写，查看模式不能修改', async () => {
  const prior = {
    ...design.rule,
    allowRepeat: true,
    writebacks: [{ sourceFieldId: 'formerSource', targetFieldId: 'formerTarget' }],
  };
  const rebound = designFor({ ...source, definitionSource: 'CODE' }, target, prior);
  expect(rebound.rule.writebacks).toEqual(prior.writebacks);
  expect(rebound.rule.allowRepeat).toBe(true);
  await render(
    <RuleSettings
      expectedOrgId="org"
      value={rebound.rule}
      source={rebound.source}
      target={target}
      onChange={vi.fn()}
      probes={[]}
      onProbesChange={vi.fn()}
      catalog={[]}
      issues={[]}
      disabled
      focus={{ scope: 'writeback', fieldId: 'formerSource', message: '失效' }}
    />,
  );
  expect(host.textContent).toContain('字段失效或不匹配（formerSource）');
  expect(host.textContent).toContain('字段失效或不匹配（formerTarget）');
  expect(host.querySelector('[aria-label="添加源单累计字段"]')).toBeNull();
  expect((host.querySelector('[aria-label="允许重复下推"]') as HTMLButtonElement).disabled).toBe(
    true,
  );
  expect(button('移除').disabled).toBe(true);
});

it('同名临时项与字段并存时，定位仅在当前页签内选择控件', async () => {
  const props = {
    expectedOrgId: 'org',
    source,
    target,
    value: design.rule,
    issues: [],
    catalog: [],
    onChange: vi.fn(),
    probes: [{ name: field.id, type: 'TEXT', value: { kind: 'FIELD' as const } }],
    onProbesChange: vi.fn(),
    disabled: false,
  };
  await render(<RuleSettings {...props} />);
  await render(
    <RuleSettings
      {...props}
      focus={{ scope: 'probe', fieldId: field.id, message: '请选择取值方式' }}
    />,
  );
  await vi.waitFor(() =>
    expect((document.activeElement as HTMLInputElement)?.value).toBe(field.id),
  );
  expect(document.activeElement?.closest('tr')?.classList.contains('sm-conversion-focused')).toBe(
    true,
  );
});

it('切换组织取消试算，下次选择源单只使用新组织', async () => {
  const page = vi
    .spyOn(billConversionApi, 'sourcePage')
    .mockResolvedValue({ total: 1, records: [sourceBill] });
  const simulate = vi.spyOn(billConversionApi, 'simulate').mockImplementation(
    (_params, signal) =>
      new Promise((_resolve, reject) => {
        signal.addEventListener('abort', () => reject(new Error('已取消')));
      }),
  );
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  const label = '选择出差申请（按完整单号查询）';
  await click(button('试算'));
  await selectRow(label, sourceBill.id);
  await click(button('开始试算'));
  await act(async () =>
    useUserStore
      .getState()
      .setUserInfo({ ...useUserStore.getState().userInfo!, currentOrgId: 'other' }),
  );
  expect(simulate.mock.calls[0]?.[1].aborted).toBe(true);
  expect(document.querySelector('[role=dialog]')).toBeNull();
  await click(button('试算'));
  expect(button('开始试算').disabled).toBe(true);
  await selectRow(label, sourceBill.id);
  expect(page.mock.calls.at(-1)?.[0].expectedOrgId).toBe('other');
});

it('已保存的对象版本失效时保留旧快照，确认更新后校验新版本，必须保存才能发布', async () => {
  const updated = { ...target, version: 2, fields: [{ ...field, name: '申请事由' }] };
  client.setQueryData(billObjectKeys.lists(), [source, updated]);
  client.setQueryData(billObjectKeys.detail(target.objectKey, 2), updated);
  const validate = vi.spyOn(billConversionApi, 'validate').mockResolvedValue([]);
  await render(
    <BillConversionEditPage {...app} billId={existing.id} operationType={OperationType.EDIT} />,
  );
  expect(button('保存').disabled).toBe(true);
  expect(button('试算').disabled).toBe(true);
  await click(button('核对差异'));
  expect(document.querySelector('[role=dialog]')?.textContent).toContain('申请事由');
  await click(button('更新并校验'));
  expect(validate.mock.calls[0]?.[0].target.version).toBe(2);
  await vi.waitFor(() => expect(button('保存').disabled).toBe(false));
  expect(button('发布').disabled).toBe(true);
});

it('试算跨次保留选单，临时参数变化后不展示旧请求或将其写入缓存', async () => {
  const item = sourceBill;
  const sourcePage = vi
    .spyOn(billConversionApi, 'sourcePage')
    .mockResolvedValue({ total: 1, records: [item] });
  let finish!: (result: Simulation) => void;
  const simulate = vi
    .spyOn(billConversionApi, 'simulate')
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    )
    .mockResolvedValue({
      ...simulation,
      head: null,
      status: 'FAILED',
      issues: [{ scope: 'probe', fieldId: '天数', message: '试算项类型不匹配' }],
    });
  const props = { design, orgId: 'org', onClose: vi.fn(), onFocus: vi.fn(), probes: [] };
  await render(<SimulationDialog open {...props} />);
  expect(document.querySelector('.sm-app-modal--body-fixed')).not.toBeNull();
  await selectRow('选择出差申请（按完整单号查询）', item.id);
  expect(sourcePage.mock.calls[0]?.[0]).toMatchObject({
    objectKey: source.objectKey,
    expectedOrgId: 'org',
    version: 1,
  });
  await click(button('开始试算'));
  expect(simulate.mock.calls[0]?.[0]).toMatchObject({
    sourceId: item.id,
    sourceVersion: 4,
    expectedOrgId: 'org',
  });
  await render(
    <SimulationDialog
      open
      {...props}
      probes={[{ name: '天数', type: 'DECIMAL', value: { kind: 'LITERAL', literal: '3' } }]}
    />,
  );
  expect(simulate.mock.calls[0]?.[1].aborted).toBe(true);
  await act(async () => finish(simulation));
  expect(document.body.textContent).not.toContain('试算通过');
  await click(button('开始试算'));
  expect(document.body.textContent).toContain('试算项类型不匹配');
  await click(button('临时试算项·天数'));
  expect(props.onClose).toHaveBeenCalledOnce();
  expect(props.onFocus).not.toHaveBeenCalled();
  await render(<SimulationDialog open={false} {...props} />);
  expect(props.onFocus).toHaveBeenCalledWith(
    expect.objectContaining({ scope: 'probe', fieldId: '天数' }),
  );
  await render(<SimulationDialog open {...props} />);
  expect(button('开始试算').disabled).toBe(false);
  expect(document.body.textContent).not.toContain('试算项类型不匹配');
  expect(client.getMutationCache().getAll()).toEqual([]);
});

it('按授权的同版本布局渲染只读候选，不执行界面插件或注入样例', async () => {
  const published: PublishedBill = {
    orgId: 'org',
    publishedVersion: 1,
    permissions: ['listPage', 'detail', 'save'],
    definition: {
      objectKey: target.objectKey,
      name: target.name,
      entities: [
        {
          id: 'head',
          key: 'head',
          name: '单头',
          fields: [
            { id: field.id, key: 'title', name: '事由', type: 'TEXT' },
            { id: 'manager', key: 'managerId', name: '负责人', type: 'USER', target: 'USER' },
          ],
        },
        {
          id: 'costs',
          key: 'items',
          name: '预计费用',
          fields: [{ id: 'project-id', key: 'project', name: '项目', type: 'TEXT' }],
        },
      ],
      layout: {
        id: 'root',
        type: 'Flex',
        children: [
          {
            id: 'panel',
            type: 'FieldPanel',
            children: [
              { id: 'subject', type: 'Field', fieldId: field.id },
              { id: 'person', type: 'Field', fieldId: 'manager' },
            ],
          },
          {
            id: 'table',
            type: 'EntryTable',
            entityId: 'costs',
            children: [{ id: 'project', type: 'Field', fieldId: 'project-id' }],
          },
        ],
      },
      listFields: ['title'],
      operations: ['save'],
      plugins: [],
    },
  };
  client.setQueryData(billQueryKeys.definition(target.objectKey), published);
  const candidate = {
    ...simulation,
    head: {
      values: { title: '调研项目', managerId: '802' },
      references: { managerId: [{ id: '802', name: '张明', number: 'USER802' }] },
    },
    entries: { items: [{ values: { project: '交通费' }, references: {} }] },
  };
  await render(<CandidateBill target={target} result={candidate} />);
  const inputs = [...host.querySelectorAll('input')];
  for (const value of ['调研项目', '张明', '交通费'])
    expect(
      inputs.some((input) => input.value === value && input.disabled),
      value,
    ).toBe(true);
  expect(inputs.some((input) => input.value === '创建时生成')).toBe(true);
  await render(<CandidateBill target={{ ...target, version: 2 }} result={simulation} />);
  expect(host.textContent).toContain('目标布局版本已变化');
  expect(host.querySelector('input')).toBeNull();
});

it('保活转换页按新定位请求切换插件，保留已修改名称', async () => {
  const plugins = ['trim.v1', 'format.v1'].map((key) => ({ key, enabled: true, bindings: {} }));
  client.setQueryData(billConversionKeys.detail(existing.id), {
    ...existing,
    rule: { ...existing.rule, plugins },
  });
  function show(bindingId: string, revision: string) {
    return render(
      <BillConversionEditPage
        {...app}
        billId={existing.id}
        operationType={OperationType.EDIT}
        context={{ bindingId, revision }}
      />,
    );
  }
  await show('trim.v1', '1');
  expect(host.querySelector('.sm-conversion-focused')?.textContent).toContain('trim.v1');
  await changeName('未保存的名称');
  await show('format.v1', '2');
  expect(host.querySelector('.sm-conversion-focused')?.textContent).toContain('format.v1');
  expect(host.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe('未保存的名称');
});

it('插件按阶段限制排序，写参数只允许选择同型且可写的目标字段', async () => {
  const onChange = vi.fn();
  const plugin: PluginSpec = {
    key: 'trim.v1',
    name: '整理事由',
    stage: 'AFTER',
    parameters: { text: 'TEXT' },
    writes: ['text'],
    safe: true,
    kind: 'JAVA',
  };
  const before = {
    ...plugin,
    key: 'check.v1',
    name: '检查内容',
    stage: 'BEFORE' as const,
    writes: [],
  };
  const catalog = [plugin, before, { ...plugin, key: 'format.v1', name: '格式化' }];
  const plugins = catalog.map((spec) => ({ key: spec.key, enabled: true, bindings: {} }));
  await render(
    <PluginSettings
      expectedOrgId="org"
      source={source}
      target={target}
      value={{ ...design.rule, plugins }}
      issues={[]}
      catalog={catalog}
      onChange={onChange}
      probes={[]}
      onProbesChange={vi.fn()}
      disabled={false}
    />,
  );
  const moves = [...host.querySelectorAll('button')].filter(
    (element) => element.textContent === '下移',
  );
  expect(moves[0]?.disabled).toBe(true);
  await click(moves[1]!);
  expect(onChange.mock.calls[0]?.[0].plugins.map((item: PluginSpec) => item.key)).toEqual([
    'format.v1',
    'check.v1',
    'trim.v1',
  ]);
  await act(async () => {
    host
      .querySelector('[aria-label="整理事由 · text"]')!
      .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
  });
  expect(document.querySelector('[title="合计（summary）"]')).toBeNull();
  await click(document.querySelector<HTMLElement>('[title="事由（title）"]')!);
  expect(onChange.mock.calls[1]?.[0].plugins[0].bindings).toEqual({ text: field.id });
});

it('按对象对去重路线，稳定标识重绑不会把旧值迁移到同名新字段', () => {
  const objects = new Map([source, target].map((item) => [item.objectKey, item]));
  const { scopes } = routeTree([existing, existing], objects);
  expect(scopes.size).toBe(5);
  expect(scopes.get('app:demo.office')).toEqual({ domain: 'demo', app: 'office' });
  expect(dependencyState(existing, objects)).toBe('正常');
  const unsupported = new Map(objects);
  unsupported.set(target.objectKey, {
    ...target,
    definitionSource: 'CODE',
    supportsPushReceipt: false,
  });
  expect(dependencyState(existing, unsupported)).toBe('不可用');
  const next = {
    ...target,
    version: 2,
    fields: [{ ...field, id: 'new-id' }],
    entries: [{ id: 'cost', key: 'cost', name: '费用', fields: [field] }],
  };
  const rule = {
    ...design.rule,
    mappings: [
      {
        target: { scope: 'head', fieldId: field.id },
        value: { kind: 'LITERAL' as const, literal: '旧值' },
        onNull: 'ERROR' as const,
      },
    ],
  };
  const rebound = designFor(source, next, rule);
  expect(schemaChanges('目标单据', target, next).some((row) => row.after === '已移除')).toBe(true);
  expect(rebound.rule.mappings).toEqual([]);
  expect(rebound.rule.entries).toEqual([{ targetEntryId: 'cost', mode: 'EMPTY' }]);
  expect(rule.mappings).toHaveLength(1);
});

it('重绑后计数目标不再有默认值时保留行筛选，修正隐藏的空值策略', () => {
  const from = {
    ...source,
    fields: [],
    entries: [{ id: 'detail', key: 'detail', name: '明细', fields: [field] }],
  };
  const count = {
    ...field,
    id: 'count',
    key: 'count',
    name: '行数',
    type: 'INTEGER',
    maxLength: null,
    defaulted: true,
  };
  const to = { ...target, fields: [count] };
  const rule = designFor(from, to).rule;
  rule.mappings.push({
    target: { scope: 'head', fieldId: count.id },
    onNull: 'OMIT',
    aggregate: {
      sourceEntryId: 'detail',
      mode: 'COUNT',
      skipNull: false,
      filter: {
        logic: 'ALL',
        conditions: [
          { left: { kind: 'FIELD', scope: 'detail', fieldId: field.id }, operator: 'NOT_EMPTY' },
        ],
      },
    },
  });
  const next = { ...to, version: 2, fields: [{ ...count, defaulted: false }] };
  const rebound = designFor(from, next, rule);
  expect(rebound.rule.mappings).toEqual([{ ...rule.mappings[0], onNull: 'ERROR' }]);
  expect(rule.mappings[0]?.onNull).toBe('OMIT');
});
