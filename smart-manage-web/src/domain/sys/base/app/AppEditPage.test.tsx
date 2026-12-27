// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { expect, it, vi } from 'vitest';
import EditPage from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import AppEditPage from './AppEditPage';
import { appAccess } from './permissions';
import { appApi } from './api';
import { appQueryKeys } from './queryKeys';
import { menuQueryKeys } from '../menu/queryKeys';
import { permissionQueryKeys } from '../permission/queryKeys';
import { quickLaunchQueryKeys } from '../user/quickLaunchApi';

vi.mock('@/domain/common/page/edit/EditPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => ({ success: vi.fn(), warning: vi.fn(), fromError: vi.fn() }),
}));

it('仅有保存权限时新增应用后退出，已撤销详情权限时禁止读取并阻断已缓存页面', async () => {
  installJsdomBrowserStubs();
  const client = new QueryClient();
  const root = createRoot(document.createElement('div'));
  const exit = vi.spyOn(useWorkbenchStore.getState(), 'removeContentTab').mockResolvedValue();
  const save = vi.spyOn(appApi, 'save').mockResolvedValue('42');
  const detail = vi.spyOn(appApi, 'detail');
  const affected = [
    appQueryKeys.list({}),
    menuQueryKeys.userByApp('base'),
    permissionQueryKeys.catalog(),
    quickLaunchQueryKeys.list({ scope: 'SYSTEM' }),
  ];
  for (const key of affected) client.setQueryData(key, []);
  client.setQueryData(
    ['current-user-permissions', appAccess.prefix],
    [appAccess.permissions.list, appAccess.permissions.save],
  );
  const render = (id?: string) =>
    act(async () =>
      root.render(
        <QueryClientProvider client={client}>
          <AppEditPage
            key={id ?? 'create'}
            appNumber="base"
            tabKey="app"
            componentKey="sys/base/app/edit"
            active
            title="应用"
            operationType={id ? OperationType.EDIT : OperationType.ADDNEW}
            billId={id}
          />
        </QueryClientProvider>,
      ),
    );
  const page = () => vi.mocked(EditPage).mock.lastCall![0];
  try {
    await render();
    await act(async () => {
      await page().onSave!({ number: 'DEMO', name: '示例', domain: { id: '1' } });
    });
    expect(save).toHaveBeenCalledOnce();
    expect(exit).toHaveBeenCalledWith('base', 'app');
    for (const key of affected) expect(client.getQueryState(key)?.isInvalidated).toBe(true);
    client.setQueryData(appQueryKeys.detail('42'), { name: '示例', number: 'DEMO' });
    await render('42');
    expect(page().error).toBeTruthy();
    expect(detail).not.toHaveBeenCalled();
  } finally {
    await act(async () => root.unmount());
    client.clear();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
