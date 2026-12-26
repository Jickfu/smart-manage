// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { ConfigProvider } from 'antd';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { OperationType } from '@/domain/common/page/types';
import { menuAccess } from './permissions';
import { menuQueryKeys } from './queryKeys';
import MenuEditPage from './MenuEditPage';

vi.mock('@/domain/sys/base/app/api', () => ({ fetchAppsAll: async () => [] }));
vi.mock('@/domain/common/page/edit/useEditSavePostCommit', () => ({
  useEditSavePostCommit: () => ({ isAddNew: false }),
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => vi.fn(),
}));
vi.mock('@/domain/common/component/RefSelector', () => ({
  default: ({
    modalTitle,
    disabled,
    onChange,
    value,
    selectorKey,
  }: {
    modalTitle: string;
    disabled: boolean;
    onChange: (next: { id: string }) => void;
    value?: { id: string };
    selectorKey: string[];
  }) => (
    <button
      type="button"
      aria-label={modalTitle}
      disabled={disabled}
      data-query={JSON.stringify(selectorKey)}
      onClick={() => onChange({ id: modalTitle === '选择应用' ? '6' : '51' })}
    >
      {value?.id}
    </button>
  ),
}));

it('重选同一功能保留权限，跨应用时清空功能并停用权限选择', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient({ defaultOptions: { queries: { staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', menuAccess.prefix], ['*']);
  client.setQueryData(menuQueryKeys.detail('1'), {
    id: '1',
    name: '菜单',
    version: 1,
    level: 1,
    app: { id: '5' },
    feature: { id: '51' },
    permission: { id: '511' },
    targetType: 'INTERNAL_PAGE',
  });
  const container = document.createElement('div');
  const root = createRoot(container);
  const field = (label: string) =>
    container.querySelector<HTMLButtonElement>(`button[aria-label="${label}"]`)!;
  try {
    await act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <ConfigProvider theme={{ zeroRuntime: true }}>
            <MenuEditPage
              appNumber="base"
              tabKey="menu"
              componentKey="menu"
              title="菜单"
              billId="1"
              active
              operationType={OperationType.EDIT}
            />
          </ConfigProvider>
        </QueryClientProvider>,
      ),
    );
    expect(field('选择权限').textContent).toBe('511');
    await act(async () => field('选择功能').click());
    expect(field('选择权限').textContent).toBe('511');
    await act(async () => field('选择应用').click());
    expect(field('选择功能').textContent).toBe('');
    expect(field('选择权限').textContent).toBe('');
    expect(field('选择权限').disabled).toBe(true);
    expect(JSON.parse(field('选择权限').dataset.query!)).toEqual(['sys-perm-menu', '6', null]);
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
