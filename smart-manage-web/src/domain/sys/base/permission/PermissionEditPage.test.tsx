// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { permissionApi } from './api';
import PermissionEditPage from './PermissionEditPage';
import { permissionQueryKeys } from './queryKeys';
import type { PermissionDetailVO } from './types';

const mocks = vi.hoisted(() => ({
  canSave: true,
  feedback: { success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
}));
vi.mock('./api', () => ({
  permissionApi: { detail: vi.fn(), save: vi.fn(), selectOwners: vi.fn() },
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => mocks.canSave }),
}));
vi.mock('@/domain/common/page/edit/ModalEditPage', () => ({
  default: ({
    fields,
    initialValues,
    onSave,
  }: {
    fields: EditField[];
    initialValues: Record<string, unknown>;
    onSave: (values: Record<string, unknown>) => Promise<void>;
  }) => (
    <>
      {fields.map((field) => (
        <input key={field.dataIndex} name={field.dataIndex} disabled={field.disabled} />
      ))}
      <button onClick={() => onSave({ ...initialValues, name: '新名称' })}>保存</button>
    </>
  ),
}));

let root: Root;
let container: HTMLDivElement;
let client: QueryClient;
beforeEach(() => {
  vi.clearAllMocks();
  mocks.canSave = true;
  client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  container = document.createElement('div');
  root = createRoot(container);
});
afterEach(async () => {
  await act(async () => root.unmount());
  client.clear();
});

async function render(source: PermissionDetailVO['source'], referenced = false) {
  const detail: PermissionDetailVO = {
    id: '42',
    name: '原名',
    number: 'test:entry',
    source,
    referenced,
    version: 3,
    app: { id: '11', name: '测试应用', number: 'test' },
  };
  vi.mocked(permissionApi.detail).mockResolvedValue(detail);
  vi.mocked(permissionApi.save).mockResolvedValue('42');
  client.setQueryData(permissionQueryKeys.detail('42'), detail);
  await act(async () =>
    root.render(
      <QueryClientProvider client={client}>
        <PermissionEditPage
          open
          permissionId="42"
          catalog={[]}
          onClose={vi.fn()}
          onSaved={vi.fn()}
        />
      </QueryClientProvider>,
    ),
  );
}

it('内置应用级权限只能改名称，保存保留原编码、应用和版本', async () => {
  await render('SYSTEM');
  expect(
    [...container.querySelectorAll('input:disabled')].map((input) => input.getAttribute('name')),
  ).toEqual(['number', 'owner']);
  await act(async () => container.querySelector('button')!.click());
  expect(permissionApi.save).toHaveBeenCalledWith({
    id: '42',
    version: 3,
    name: '新名称',
    number: 'test:entry',
    appId: '11',
  });
  expect(permissionApi.selectOwners).not.toHaveBeenCalled();
});

it('已有自定义权限固定编码，无引用时可改归属，失去保存权限后立即切为只读', async () => {
  await render('CUSTOM');
  expect(
    [...container.querySelectorAll('input:disabled')].map((input) => input.getAttribute('name')),
  ).toEqual(['number']);
  mocks.canSave = false;
  await render('CUSTOM');
  expect(container.querySelectorAll('input:disabled')).toHaveLength(3);
});

it('菜单或角色仍引用的自定义权限仅允许改名称', async () => {
  await render('CUSTOM', true);
  expect(
    [...container.querySelectorAll('input:disabled')].map((input) => input.getAttribute('name')),
  ).toEqual(['number', 'owner']);
});
