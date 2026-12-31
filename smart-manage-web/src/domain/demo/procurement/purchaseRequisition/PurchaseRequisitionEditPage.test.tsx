// @vitest-environment jsdom
import { ConfigProvider } from 'antd';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { useWorkbenchStore } from '@/stores/workbench';
import { useUserStore } from '@/stores/user';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { businessAttachmentApi } from '@/domain/common/attachment/api';
import type { BusinessAttachment } from '@/domain/common/attachment/types';
import { OperationType } from '@/domain/common/page/types';
import { purchaseRequisitionApi } from './api';
import { purchaseRequisitionAccess } from './permissions';
import { purchaseRequisitionQueryKeys } from './queryKeys';
import PurchaseRequisitionEditPage from './PurchaseRequisitionEditPage';

vi.mock('./api', () => ({
  purchaseRequisitionApi: {
    save: vi.fn(),
    submit: vi.fn(),
    detail: vi.fn(),
    createNewData: vi.fn(),
  },
}));
vi.mock('@/domain/common/attachment/api', () => ({ businessAttachmentApi: { upload: vi.fn() } }));
// 使用真实明细表，覆盖提交期间选择列消失时表单项的挂载与校验。
vi.mock('@/domain/common/component/BeijingDatePicker', () => ({ BeijingDatePicker: () => null }));
const feedback = vi.hoisted(() => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
const detail = {
  id: 'order',
  version: 1,
  number: 'PR',
  subject: '采购',
  bizDate: '2026-09-22',
  billStatus: 'A',
  applicantId: 'user',
  orgId: 'org',
  entries: [{ materialName: '物料', unit: '个', quantity: '9999999999999.999999' }],
  attachments: [],
};
let root: Root;
let container: HTMLElement;
let client: QueryClient;

beforeEach(() => {
  installJsdomBrowserStubs();
  useUserStore.getState().setUserInfo({
    id: 'user',
    username: 'tester',
    name: '测试用户',
    avatar: '',
    administrator: false,
    themeColor: '',
    assignments: [],
    currentOrgId: 'org-A',
  });
  vi.clearAllMocks();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', purchaseRequisitionAccess.prefix], ['*']);
  client.setQueryData(purchaseRequisitionQueryKeys.detail(detail.id), detail);
  vi.mocked(purchaseRequisitionApi.detail).mockResolvedValue(detail);
  vi.mocked(purchaseRequisitionApi.save).mockResolvedValue(detail.id);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
});

async function renderPage(operationType: OperationType) {
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <PurchaseRequisitionEditPage
            key={operationType}
            appNumber="demo"
            componentKey="requisition"
            tabKey="test"
            title="采购申请"
            active
            billId={operationType === OperationType.EDIT ? detail.id : undefined}
            operationType={operationType}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
}

afterEach(async () => {
  await act(async () => root.unmount());
  useUserStore.getState().clearUser();
  container.remove();
  client.clear();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function button(label: string) {
  const element = [...container.querySelectorAll('button')].find(
    (candidate) => candidate.textContent?.replace(/\s/g, '') === label,
  );
  expect(element).toBeTruthy();
  return element!;
}

it('新开草稿时窗口组织已经过期，阻断编辑并提示切回原组织', async () => {
  client.setQueryData(purchaseRequisitionQueryKeys.createNewData('test'), {
    applicantId: 'user',
    orgId: 'org-B',
    bizDate: detail.bizDate,
    entries: [],
    attachments: [],
  });
  await renderPage(OperationType.ADDNEW);
  expect(container.textContent).toContain('当前组织已变化');
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
});

it.each([
  ['保存', 'save'],
  ['提交', 'submit'],
] as const)('另一个窗口切换组织后，新增%s仍提交初始组织且冲突后保留草稿', async (label, action) => {
  const draft = {
    applicantId: 'user',
    orgId: 'org-A',
    bizDate: detail.bizDate,
    entries: detail.entries,
    attachments: [],
  };
  client.setQueryData(purchaseRequisitionQueryKeys.createNewData('test'), draft);
  vi.mocked(purchaseRequisitionApi.createNewData).mockResolvedValue({ ...draft, orgId: 'org-B' });
  const conflict = new Error('当前组织已变化');
  vi.mocked(purchaseRequisitionApi[action]).mockRejectedValueOnce(conflict);
  await renderPage(OperationType.ADDNEW);
  const subject = container.querySelector<HTMLInputElement>('input[id$="_subject"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      subject,
      '原组织草稿',
    );
    subject.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => {
    await client.invalidateQueries({ queryKey: purchaseRequisitionQueryKeys.all });
    button(label).click();
  });
  expect(container.textContent).not.toContain('数量须大于 0');
  expect(vi.mocked(purchaseRequisitionApi[action]).mock.calls[0]?.[0]).not.toHaveProperty('number');
  expect(purchaseRequisitionApi[action]).toHaveBeenCalledWith(
    expect.objectContaining({ expectedOrgId: 'org-A', subject: '原组织草稿' }),
  );
  expect(feedback.fromError).toHaveBeenCalledWith(conflict);
  expect(subject.value).toBe('原组织草稿');
});

it('其他单据刷新缓存时保留采购草稿和原版明细，冲突后重开才使用新快照', async () => {
  await renderPage(OperationType.EDIT);
  const subject = container.querySelector<HTMLInputElement>('input[id$="_subject"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      subject,
      '当前草稿',
    );
    subject.dispatchEvent(new Event('input', { bubbles: true }));
  });
  const refreshed = {
    ...detail,
    subject: '他人修改',
    version: 2,
    entries: [{ ...detail.entries[0]!, quantity: '2' }],
  };
  vi.mocked(purchaseRequisitionApi.detail).mockResolvedValue(refreshed);
  await act(async () => {
    await client.invalidateQueries({ queryKey: purchaseRequisitionQueryKeys.all });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(subject.value).toBe('当前草稿');
  expect(container.textContent).toContain('已发生变化');
  vi.mocked(purchaseRequisitionApi.save).mockRejectedValueOnce(new Error('版本冲突'));
  await act(async () => button('保存').click());
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: 1,
      subject: '当前草稿',
      entries: [expect.objectContaining({ quantity: detail.entries[0]!.quantity })],
    }),
  );
  expect(subject.value).toBe('当前草稿');
  await act(async () => root.render(null));
  await renderPage(OperationType.EDIT);
  expect(container.querySelector<HTMLInputElement>('input[id$="_subject"]')!.value).toBe(
    '他人修改',
  );
});

it('并行上传时阻断保存和提交，取消的文件不绑定，数量按十进制字符串保存', async () => {
  await renderPage(OperationType.EDIT);
  let complete!: (file: BusinessAttachment) => void;
  let cancel!: () => void;
  vi.mocked(businessAttachmentApi.upload)
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          complete = resolve;
        }),
    )
    .mockImplementationOnce(
      (_type, _file, options) =>
        new Promise((_resolve, reject) => {
          cancel = () => reject(new Error('取消'));
          options?.signal?.addEventListener('abort', cancel);
        }),
    );
  const fileInput = container.querySelector<HTMLInputElement>('input[type=file]')!;
  await act(async () => {
    Object.defineProperty(fileInput, 'files', {
      value: [new File(['first'], 'first.txt'), new File(['second'], 'second.txt')],
    });
    fileInput.dispatchEvent(new Event('change', { bubbles: true }));
  });
  expect(businessAttachmentApi.upload).toHaveBeenCalledTimes(2);
  expect(button('保存').disabled).toBe(true);
  expect(button('提交').disabled).toBe(true);
  await act(async () => {
    button('提交').click();
    button('保存').click();
  });
  expect(purchaseRequisitionApi.submit).not.toHaveBeenCalled();
  expect(purchaseRequisitionApi.save).not.toHaveBeenCalled();
  await act(async () =>
    complete({
      id: 'first',
      businessAttachmentId: 'first',
      originalName: 'first.txt',
      isTemp: true,
      uploadSessionId: 'session',
    }),
  );
  expect(button('提交').disabled).toBe(true);
  await act(async () => button('取消上传').click());
  expect(button('保存').disabled).toBe(false);
  expect(button('提交').disabled).toBe(false);
  await act(async () => {
    button('保存').click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(feedback.warning).not.toHaveBeenCalled();
  expect(feedback.fromError).not.toHaveBeenCalled();
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      attachmentIds: ['first'],
      attachmentUploadSessions: { first: 'session' },
      entries: [expect.objectContaining({ quantity: '9999999999999.999999' })],
    }),
  );
});

async function enterQuantity(value: string) {
  const input = container.querySelector<HTMLInputElement>('input[role=spinbutton]')!;
  const setValue = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!;
  await act(async () => {
    input.focus();
    setValue.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => input.blur());
  return input;
}

it.each(['0', '0.0000001', '10000000000000'])(
  '拒绝数量 %s，失焦不自动改写输入',
  async (invalid) => {
    await renderPage(OperationType.EDIT);
    const input = await enterQuantity(invalid);
    expect(input.value).toBe(invalid);
    expect(input.getAttribute('aria-invalid')).toBe('true');
  },
);

it('按最小正数量保存', async () => {
  await renderPage(OperationType.EDIT);
  await enterQuantity('0.000001');
  await act(async () => {
    button('保存').click();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      entries: [expect.objectContaining({ quantity: '0.000001' })],
    }),
  );
});

it('首个附件上传期间详情刷新，保存时同时保留新回显的正式附件和上传会话', async () => {
  await renderPage(OperationType.EDIT);
  let complete!: (file: BusinessAttachment) => void;
  vi.mocked(businessAttachmentApi.upload).mockReturnValueOnce(
    new Promise((resolve) => {
      complete = resolve;
    }),
  );
  const fileInput = container.querySelector<HTMLInputElement>('input[type=file]')!;
  await act(async () => {
    Object.defineProperty(fileInput, 'files', { value: [new File(['new'], 'new.txt')] });
    fileInput.dispatchEvent(new Event('change', { bubbles: true }));
  });
  expect(button('保存').disabled).toBe(true);
  await act(async () => {
    client.setQueryData(purchaseRequisitionQueryKeys.detail(detail.id), {
      ...detail,
      version: 2,
      attachments: [{ id: 'saved', businessAttachmentId: 'saved', originalName: 'saved.txt' }],
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain('saved.txt');
  await act(async () =>
    complete({
      id: 'new',
      businessAttachmentId: 'new',
      originalName: 'new.txt',
      isTemp: true,
      uploadSessionId: 'session',
    }),
  );
  expect(container.textContent).toContain('new.txt');
  await act(async () => button('保存').click());
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: 2,
      attachmentIds: ['saved', 'new'],
      attachmentUploadSessions: { new: 'session' },
    }),
  );
});

it('只有保存权限时新增后关闭草稿并更新列表和概览，撤销详情后不显示已有缓存', async () => {
  const exit = vi.spyOn(useWorkbenchStore.getState(), 'removeContentTab').mockResolvedValue();
  client.setQueryData(
    ['current-user-permissions', purchaseRequisitionAccess.prefix],
    [purchaseRequisitionAccess.permissions.save],
  );
  const list = purchaseRequisitionQueryKeys.list({});
  client.setQueryData(list, []);
  const summary = purchaseRequisitionQueryKeys.summary();
  client.setQueryData(summary, {});
  client.setQueryData(purchaseRequisitionQueryKeys.createNewData('test'), {
    applicantId: 'user',
    orgId: 'org-A',
    bizDate: detail.bizDate,
    entries: detail.entries,
    attachments: [],
  });
  await renderPage(OperationType.ADDNEW);
  const subject = container.querySelector<HTMLInputElement>('input[id$="_subject"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
      subject,
      '采购主题',
    );
    subject.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () => button('保存').click());
  expect(purchaseRequisitionApi.save).toHaveBeenCalledOnce();
  expect(exit).toHaveBeenCalledWith('demo', 'test');
  expect(client.getQueryState(list)?.isInvalidated).toBe(true);
  expect(client.getQueryState(summary)?.isInvalidated).toBe(true);
  await renderPage(OperationType.EDIT);
  expect(container.textContent).toContain('没有访问此采购申请的权限');
  expect(container.querySelector<HTMLInputElement>('input[id$="_subject"]')?.value).not.toBe(
    detail.subject,
  );
  expect(purchaseRequisitionApi.detail).not.toHaveBeenCalled();
});

it('仅有详情和提交权限时可以编辑完整暂存单，不能新增附件', async () => {
  const { prefix, permissions } = purchaseRequisitionAccess;
  client.setQueryData(
    ['current-user-permissions', prefix],
    [permissions.detail, permissions.submit],
  );
  await renderPage(OperationType.EDIT);
  expect(container.querySelector<HTMLInputElement>('input[id$="_subject"]')!.disabled).toBe(false);
  expect(button('提交').disabled).toBe(false);
  expect(container.querySelector('input[type=file]')).toBeNull();
});

it('只勾选时详情换版清空原选择，重排开始后仍按冻结版本维护明细', async () => {
  const rows = ['first', 'second', 'third'].map((id) => ({ ...detail.entries[0]!, id }));
  const existing = { ...detail, entries: rows.slice(0, 2) };
  const key = purchaseRequisitionQueryKeys.detail(detail.id);
  client.setQueryData(key, existing);
  vi.mocked(purchaseRequisitionApi.detail).mockResolvedValue(existing);
  await renderPage(OperationType.EDIT);
  const selectSecond = async () => {
    const records = container.querySelectorAll<HTMLElement>(
      '.sm-purchase-requisition-entries tbody tr[data-row-key]',
    );
    await act(async () => records[1]!.click());
  };
  const refresh = async (version: number, entries: typeof rows) => {
    await act(async () => {
      client.setQueryData(key, { ...existing, version, entries });
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  };
  await selectSecond();
  expect(button('上移').disabled).toBe(false);
  expect(button('下移').disabled).toBe(true);
  await refresh(2, rows);
  expect(button('删除').disabled).toBe(true);
  expect(button('上移').disabled).toBe(true);
  await selectSecond();
  expect(button('下移').disabled).toBe(false);
  await act(async () => button('下移').click());
  await refresh(3, rows.slice(0, 1));
  expect(button('上移').disabled).toBe(false);
  expect(button('下移').disabled).toBe(true);
  await act(async () => button('保存').click());
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      version: 2,
      entries: ['first', 'third', 'second'].map((id) => expect.objectContaining({ id })),
      removedEntryIds: [],
    }),
  );
});

it('相同的明细重排后按原 ID 更新，仅明确删除的行进入移除清单', async () => {
  const existing = {
    ...detail,
    orgId: 'org-A',
    entries: ['first', 'second', 'third'].map((id) => ({ ...detail.entries[0]!, id })),
  };
  client.setQueryData(purchaseRequisitionQueryKeys.detail(detail.id), existing);
  vi.mocked(purchaseRequisitionApi.detail).mockResolvedValue(existing);
  await renderPage(OperationType.EDIT);
  await act(async () => {
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(button('上下游').disabled).toBe(false);
  const select = async (index: number) => {
    const rows = container.querySelectorAll<HTMLElement>(
      '.sm-purchase-requisition-entries tbody tr[data-row-key]',
    );
    expect(rows).toHaveLength(3);
    await act(async () => rows[index]!.click());
  };
  await select(0);
  expect(button('下移').disabled).toBe(false);
  await act(async () => button('下移').click());
  expect(button('下推').disabled).toBe(true);
  await select(2);
  await act(async () => button('删除').click());
  await act(async () => button('保存').click());
  expect(purchaseRequisitionApi.save).toHaveBeenCalledWith(
    expect.objectContaining({
      entries: [
        expect.objectContaining({ id: 'second', sort: 1 }),
        expect.objectContaining({ id: 'first', sort: 2 }),
      ],
      removedEntryIds: ['third'],
    }),
  );
});
