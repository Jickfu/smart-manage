// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import { emailRecordQueryKeys } from './queryKeys';
import { emailApi } from './api';
import EmailRecordPage from './EmailRecordPage';

vi.mock('./api', () => ({ emailApi: { recordList: vi.fn(), cancel: vi.fn() } }));
vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn() }),
}));
const records = vi.hoisted(() =>
  ['FAILED', 'UNKNOWN', 'CANCELLED', 'PENDING', 'RETRY_WAIT', 'SUCCESS', 'SENDING'].flatMap(
    (status) =>
      [true, false].map((sensitiveContent) => ({
        id: `${status}-${sensitiveContent}`,
        status,
        version: 5,
        sensitiveContent,
      })),
  ),
);
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records,
    selectionScope: { key: 'mail', total: records.length, updatedAt: 1, blocked: false },
    query: { isLoading: false },
  }),
}));

it('所有敏感邮件都禁止重发，普通邮件只允许失败、未知和已取消记录重发', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const client = new QueryClient();
  const root = createRoot(document.createElement('div'));
  const list = () => vi.mocked(ListPage).mock.lastCall![0];
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <EmailRecordPage
            appNumber="message"
            tabKey="mail"
            componentKey="mail"
            title="发送记录"
            active
          />
        </QueryClientProvider>,
      ),
    );
    for (const record of records) {
      await act(async () => list().onSelectChange!([record.id]));
      const retry = list().toolbarActions!.find((action) => action.key === 'retry');
      if (!retry?.key) throw new Error('缺少重发命令');
      const allowed = ['FAILED-false', 'UNKNOWN-false', 'CANCELLED-false'].includes(record.id);
      expect(retry.disabled, record.id).toBe(!allowed);
    }
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.unstubAllGlobals();
  }
});

it('按收件人列配置筛选，取消仅刷新选中邮件的详情', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const client = new QueryClient();
  const root = createRoot(document.createElement('div'));
  const list = () => vi.mocked(ListPage).mock.lastCall![0];
  const target = 'PENDING-false';
  const other = 'RETRY_WAIT-false';
  for (const id of [target, other]) client.setQueryData(emailRecordQueryKeys.detail(id), { id });
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <EmailRecordPage
            appNumber="message"
            tabKey="mail"
            componentKey="mail"
            title="发送记录"
            active
          />
        </QueryClientProvider>,
      ),
    );
    expect(list().columns.find((column) => column.key === 'toAddresses')).toMatchObject({
      dataIndex: 'to',
    });
    await act(async () => list().onSelectChange!([target]));
    const cancel = list().toolbarActions!.find((action) => action.key === 'cancel');
    if (!cancel?.key) throw new Error('缺少取消命令');
    await act(async () => cancel.onClick?.());
    expect(emailApi.cancel).toHaveBeenCalledWith({ id: target, version: 5 });
    expect(client.getQueryState(emailRecordQueryKeys.detail(target))?.isInvalidated).toBe(true);
    expect(client.getQueryState(emailRecordQueryKeys.detail(other))?.isInvalidated).toBe(false);
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.unstubAllGlobals();
  }
});
