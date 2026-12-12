// @vitest-environment jsdom
import { act, type ReactNode } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { businessAttachmentApi } from '@/domain/common/attachment/api';
import type { BusinessAttachment } from '@/domain/common/attachment/types';
import { OperationType } from '@/domain/common/page/types';
import { purchaseRequisitionApi } from './api';
import { purchaseRequisitionAccess } from './permissions';
import { purchaseRequisitionQueryKeys } from './queryKeys';
import PurchaseRequisitionEditPage from './PurchaseRequisitionEditPage';

vi.mock('./api', () => ({
  purchaseRequisitionApi: { save: vi.fn(), submit: vi.fn(), detail: vi.fn() },
}));
vi.mock('@/domain/common/attachment/api', () => ({ businessAttachmentApi: { upload: vi.fn() } }));
// 此处验证真实明细字段与上传交互，不引入表格固定列测量和日期弹层。
vi.mock('@/domain/common/component/BeijingDatePicker', () => ({ BeijingDatePicker: () => null }));
vi.mock('@/domain/common/component/EditableDetailTable', () => ({
  RequiredDetailColumnTitle: () => null,
  EditableDetailTable: ({
    dataSource,
    columns,
  }: {
    dataSource: { name: number }[];
    columns: { render: (value: undefined, field: { name: number }) => ReactNode }[];
  }) =>
    dataSource.map((field) => (
      <div key={field.name}>
        {columns.map((column, index) => (
          <div key={index}>{column.render(undefined, field)}</div>
        ))}
      </div>
    )),
}));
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

beforeEach(async () => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', purchaseRequisitionAccess.prefix], ['*']);
  client.setQueryData(purchaseRequisitionQueryKeys.detail(detail.id), detail);
  vi.mocked(purchaseRequisitionApi.detail).mockResolvedValue(detail);
  vi.mocked(purchaseRequisitionApi.save).mockResolvedValue(detail.id);
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <PurchaseRequisitionEditPage
          appNumber="demo"
          componentKey="requisition"
          tabKey="test"
          title="采购申请"
          active
          billId={detail.id}
          operationType={OperationType.EDIT}
        />
      </QueryClientProvider>,
    ),
  );
});
afterEach(async () => {
  await act(async () => root.unmount());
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

it('并行上传时阻断保存和提交，取消的文件不绑定，数量按十进制字符串保存', async () => {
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
    const input = await enterQuantity(invalid);
    expect(input.value).toBe(invalid);
    expect(input.getAttribute('aria-invalid')).toBe('true');
  },
);

it('按最小正数量保存', async () => {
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
