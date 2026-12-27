// @vitest-environment jsdom
import { act } from 'react';
import { ConfigProvider } from 'antd';
import { getCurrentPermissions } from '@/api/user';
import { businessAttachmentApi } from '@/domain/common/attachment/api';
import { orgApi } from '../org/api';
import { createRoot, type Root } from 'react-dom/client';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { OperationType } from '@/domain/common/page/types';
import { ApiError } from '@/api/ApiError';
import { useUserDeleteMutation } from './useUserDeleteMutation';
import { userAccess } from './permissions';
import { userApi } from './api';
import { userQueryKeys } from './queryKeys';
import UserEditPage from './UserEditPage';

const mocks = vi.hoisted(() => ({
  confirm: vi.fn(),
  retainFailed: vi.fn(),
  feedback: { error: vi.fn(), success: vi.fn(), warning: vi.fn(), fromError: vi.fn() },
}));
vi.mock('@/api/user', () => ({ getCurrentPermissions: vi.fn() }));
vi.mock('./api', () => ({ userApi: { save: vi.fn(), detail: vi.fn(), delete: vi.fn() } }));
vi.mock('../org/api', () => ({ orgApi: { options: vi.fn() } }));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('@/domain/common/component/useOperationConfirm', () => ({
  useOperationConfirm: () => mocks.confirm,
}));
let root: Root;
let container: HTMLElement;
let client: QueryClient;
const editPermissions = [userAccess.permissions.detail, userAccess.permissions.save];
const detail = {
  id: 'other',
  canReadSensitive: false,
  name: '原姓名',
  number: '002',
  username: 'other',
  version: 1,
  phone: '138****1234',
  email: 'a***@example.com',
  avatar: '',
  avatarAttachmentId: 'avatar',
  themeColor: '',
  assignments: [],
};
function DeleteOtherUsers() {
  const deletion = useUserDeleteMutation(mocks.retainFailed);
  return <button onClick={() => deletion.mutate(['first', 'second'])}>删除其他用户</button>;
}

beforeEach(async () => {
  installJsdomBrowserStubs();
  vi.clearAllMocks();
  client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  client.setQueryData(['current-user-permissions', userAccess.prefix], editPermissions);
  client.setQueryData(userQueryKeys.detail(detail.id), detail);
  vi.mocked(getCurrentPermissions).mockResolvedValue(editPermissions);
  vi.mocked(userApi.detail).mockResolvedValue(detail);
  vi.mocked(userApi.save).mockResolvedValue(detail.id);
  useUserStore.setState({ userInfo: { ...detail, id: 'operator', administrator: false } });
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <QueryClientProvider client={client}>
          <DeleteOtherUsers />
          <UserEditPage
            appNumber="base"
            componentKey="sys/base/user/edit"
            tabKey="test"
            title="用户"
            active
            billId={detail.id}
            operationType={OperationType.EDIT}
          />
        </QueryClientProvider>
      </ConfigProvider>,
    ),
  );
});
afterEach(async () => {
  await act(async () => root.unmount());
  container.remove();
  client.clear();
  useUserStore.getState().clearUser();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function click(label: string) {
  const button = [...container.querySelectorAll('button')].find(
    (element) => element.textContent?.replace(/\s/g, '') === label,
  );
  expect(button).toBeTruthy();
  await act(async () => button!.click());
}

it('切换操作员主题保留他人的未保存输入，脱敏联系方式不校验也不回传', async () => {
  const name = container.querySelector<HTMLInputElement>('input[id$="_name"]')!;
  expect(container.querySelector<HTMLInputElement>('input[id$="_phone"]')?.disabled).toBe(true);
  await inputValue('name', '新姓名');
  await act(async () => useUserStore.getState().setThemeColor('#112233'));
  expect(name.value).toBe('新姓名');
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '新姓名', phone: undefined, email: undefined }),
  );
  expect(userApi.detail).toHaveBeenCalledOnce();
});

it('超长姓名和工号给出字段错误，不发送保存请求', async () => {
  await inputValue('name', '姓'.repeat(256));
  await inputValue('number', '0'.repeat(101));
  await click('保存');
  expect(container.textContent).toContain('姓名不能超过255个字符');
  expect(container.textContent).toContain('工号不能超过100个字符');
  expect(userApi.save).not.toHaveBeenCalled();
});

it('仅删除头像也保留修改前的版本和关闭守卫', async () => {
  const guard = useWorkbenchStore.getState().beforeCloseCallbacks['base:test']!;
  expect(await guard()).toBe(true);
  await click('删除头像');
  await act(async () => {
    client.setQueryData(userQueryKeys.detail(detail.id), {
      ...detail,
      name: '他人修改',
      version: 2,
    });
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
  expect(container.textContent).toContain('用户已发生变化');
  mocks.confirm.mockResolvedValue(false);
  expect(await guard()).toBe(false);
  expect(mocks.confirm).toHaveBeenCalledOnce();
  vi.mocked(userApi.save).mockRejectedValueOnce(new Error('版本冲突'));
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ version: 1, name: detail.name, avatarAttachmentId: undefined }),
  );
  expect(container.textContent).toContain('用户已发生变化');
});

async function inputValue(field: string, value: string) {
  const input = container.querySelector<HTMLInputElement>(`input[id$="_${field}"]`)!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it.each([
  { label: '全部拒绝', successful: [] },
  { label: '部分成功', successful: ['first'] },
  { label: '全部成功', successful: ['first', 'second'] },
])('删除其他用户$label时只移除已删除的详情，保留无关编辑页签草稿', async ({ successful }) => {
  const ids = ['first', 'second'];
  for (const id of ids) client.setQueryData(userQueryKeys.detail(id), { ...detail, id });
  vi.mocked(userApi.delete).mockImplementation(async (id) => {
    if (successful.includes(id)) return id;
    throw new ApiError({ source: 'API', apiCode: 100403, message: '拒绝删除' });
  });
  await inputValue('name', '未保存的姓名');
  await click('删除其他用户');
  expect(mocks.retainFailed).toHaveBeenCalledWith(ids.filter((id) => !successful.includes(id)));
  for (const id of ids) {
    expect(client.getQueryData(userQueryKeys.detail(id)) === undefined).toBe(
      successful.includes(id),
    );
  }
  expect(client.getQueryData(userQueryKeys.detail(detail.id))).toBe(detail);
  expect(userApi.detail).not.toHaveBeenCalled();
  expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')!.value).toBe(
    '未保存的姓名',
  );
});

it.each([true, false])(
  '编辑中联系方式读取权限改为 %s 时，保留其他草稿且不回传旧联系方式',
  async (allowed) => {
    const changeAccess = async (readable: boolean) => {
      await act(async () => {
        client.setQueryData(
          ['current-user-permissions', userAccess.prefix],
          readable ? ['*'] : editPermissions,
        );
        client.setQueryData(
          userQueryKeys.detail(detail.id),
          readable
            ? {
                ...detail,
                canReadSensitive: true,
                phone: '13812341234',
                email: 'user@example.invalid',
              }
            : detail,
        );
        await new Promise((resolve) => setTimeout(resolve, 0));
      });
    };
    await changeAccess(!allowed);
    expect(container.querySelector<HTMLInputElement>('input[id$="_phone"]')?.value).toBe(
      allowed ? detail.phone : '13812341234',
    );
    await inputValue('name', '姓名草稿');
    await changeAccess(allowed);
    expect(container.querySelector('input[id$="_phone"], input[id$="_email"]')).toBeNull();
    expect(container.textContent).toContain('本次保存不修改联系方式');
    await click('保存');
    expect(userApi.save).toHaveBeenCalledWith(
      expect.objectContaining({ name: '姓名草稿', phone: undefined, email: undefined }),
    );
  },
);

const permissionKey = ['current-user-permissions', userAccess.prefix];
const visibleDetail = { ...detail, canReadSensitive: true, phone: '', email: 'alice@example.com' };
async function refreshData(update?: () => unknown) {
  await act(async () => {
    await update?.();
    await new Promise((resolve) => setTimeout(resolve, 0));
  });
}

it.each([
  { success: true, editName: false },
  { success: false, editName: false },
  { success: false, editName: true },
])(
  '头像上传期间刷新详情，上传成功 $success、另改姓名 $editName 时正确绑定草稿',
  async ({ success, editName }) => {
    const key = userQueryKeys.detail(detail.id);
    await refreshData(() => client.setQueryData(key, { ...detail, avatarAttachmentId: undefined }));
    let finish!: () => void;
    vi.spyOn(businessAttachmentApi, 'upload').mockImplementationOnce(async () => {
      await new Promise<void>((resolve) => {
        finish = resolve;
      });
      if (!success) throw new Error('上传失败');
      return {
        id: 'new',
        originalName: 'avatar.png',
        businessAttachmentId: 'new',
        uploadSessionId: 'session',
      };
    });
    const file = container.querySelector<HTMLInputElement>('input[type=file]')!;
    Object.defineProperty(file, 'files', {
      value: [new File(['image'], 'avatar.png', { type: 'image/png' })],
    });
    await refreshData(() => file.dispatchEvent(new Event('change', { bubbles: true })));
    expect(businessAttachmentApi.upload).toHaveBeenCalledOnce();
    await refreshData(() =>
      client.setQueryData(key, { ...detail, name: '其他人修改', version: 2 }),
    );
    if (editName) await inputValue('name', '姓名草稿');
    await refreshData(finish);
    if (!success && !editName) {
      expect(await useWorkbenchStore.getState().beforeCloseCallbacks['base:test']!()).toBe(true);
      expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe(
        '其他人修改',
      );
      return;
    }
    expect(container.textContent).toContain('用户已发生变化');
    await click('保存');
    expect(userApi.save).toHaveBeenCalledWith(
      expect.objectContaining({
        version: 1,
        name: editName ? '姓名草稿' : detail.name,
        avatarAttachmentId: success ? 'new' : undefined,
      }),
    );
  },
);

it('普通用户维护入口只读展示保留的管理员账号', async () => {
  await refreshData(() =>
    client.setQueryData(userQueryKeys.detail(detail.id), { ...detail, username: 'administrator' }),
  );
  expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.disabled).toBe(true);
  expect(container.textContent?.replace(/\s/g, '')).not.toContain('保存');
  expect(container.textContent).not.toContain('删除头像');
  expect(container.querySelector('.sm-user-assignment-actions')).toBeNull();
});

it('已有用户失去详情权限后阻断缓存内容和重读，恢复权限后保留其他草稿', async () => {
  await inputValue('name', '姓名草稿');
  await refreshData(() => client.setQueryData(permissionKey, [userAccess.permissions.save]));
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
  await refreshData(() => client.invalidateQueries({ queryKey: userQueryKeys.all }));
  expect(userApi.detail).not.toHaveBeenCalled();
  await click('重试');
  await refreshData();
  expect(userApi.detail).toHaveBeenCalledOnce();
  expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe('姓名草稿');
});

it('仅有详情权限时页面只读，编辑中失去保存权限保留原草稿和版本', async () => {
  const setAccess = (save: boolean) =>
    refreshData(() =>
      client.setQueryData(permissionKey, save ? editPermissions : [userAccess.permissions.detail]),
    );
  const name = container.querySelector<HTMLInputElement>('input[id$="_name"]')!;
  await setAccess(false);
  expect(name.disabled).toBe(true);
  expect(container.textContent).not.toContain('删除头像');
  expect(container.querySelector('.sm-user-assignment-actions')).toBeNull();
  await setAccess(true);
  await inputValue('name', '姓名草稿');
  await setAccess(false);
  await refreshData(() =>
    client.setQueryData(userQueryKeys.detail(detail.id), { ...detail, version: 2 }),
  );
  expect(name.disabled).toBe(true);
  expect(name.value).toBe('姓名草稿');
  expect(container.textContent).toContain('草稿已保留');
  await setAccess(true);
  expect(container.textContent).toContain('用户已发生变化');
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '姓名草稿', version: 1 }),
  );
});

it.each([true, false])('详情按最新权限返回 %s，主动复核缓存后恢复联系方式', async (readable) => {
  const next = readable ? visibleDetail : detail;
  if (!readable) {
    await refreshData(() => {
      client.setQueryData(permissionKey, ['*']);
      client.setQueryData(userQueryKeys.detail(detail.id), visibleDetail);
    });
  }
  vi.mocked(userApi.detail).mockResolvedValue(next);
  vi.mocked(getCurrentPermissions).mockResolvedValue(readable ? ['*'] : editPermissions);
  await refreshData(() => client.invalidateQueries({ queryKey: userQueryKeys.all }));
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledOnce();
  const email = container.querySelector<HTMLInputElement>('input[id$="_email"]')!;
  expect(email.value).toBe(next.email);
  expect(email.disabled).toBe(!readable);
});

it('复核后仍不匹配不循环请求，允许只读用户手动重新核对', async () => {
  vi.mocked(getCurrentPermissions).mockResolvedValue([userAccess.permissions.detail]);
  vi.mocked(userApi.detail).mockResolvedValue(visibleDetail);
  await refreshData(() => client.invalidateQueries({ queryKey: userQueryKeys.all }));
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledOnce();
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  vi.mocked(getCurrentPermissions).mockResolvedValue([
    userAccess.permissions.detail,
    userAccess.permissions.readSensitive,
  ]);
  await click('重新核对');
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledTimes(2);
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    visibleDetail.email,
  );
});

it('新详情改为脱敏且自动复核权限失败时，手动重试后恢复保存', async () => {
  await refreshData(() => {
    client.setQueryData(permissionKey, ['*']);
    client.setQueryData(userQueryKeys.detail(detail.id), visibleDetail);
  });
  vi.mocked(getCurrentPermissions).mockRejectedValueOnce(new Error('权限查询失败'));
  await refreshData(() => client.invalidateQueries({ queryKey: userQueryKeys.all }));
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledOnce();
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  await click('重试');
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledTimes(2);
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    detail.email,
  );
  await inputValue('name', '修改姓名');
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '修改姓名', email: undefined, phone: undefined }),
  );
});

it('编辑中权限查询连续失败可再次重试，恢复后提交普通草稿但省略已失效的联系方式', async () => {
  await refreshData(() => {
    client.setQueryData(permissionKey, ['*']);
    client.setQueryData(userQueryKeys.detail(detail.id), visibleDetail);
  });
  await inputValue('name', '姓名草稿');
  await inputValue('email', 'draft@example.invalid');
  vi.mocked(getCurrentPermissions)
    .mockRejectedValueOnce(new Error('权限查询失败'))
    .mockRejectedValueOnce(new Error('网络不可用'))
    .mockResolvedValue(['*']);
  await refreshData(() => client.invalidateQueries({ queryKey: permissionKey }));
  await click('重试');
  await refreshData();
  expect(container.querySelector('.sm-edit-body')?.hasAttribute('inert')).toBe(true);
  await click('重试');
  await refreshData();
  expect(getCurrentPermissions).toHaveBeenCalledTimes(3);
  expect(userApi.detail).not.toHaveBeenCalled();
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  expect(container.textContent).toContain('复核失败，本次保存不修改联系方式');
  expect(container.querySelector<HTMLInputElement>('input[id$="_name"]')?.value).toBe('姓名草稿');
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '姓名草稿', email: undefined, phone: undefined, version: 1 }),
  );
});

it.each([true, false])('权限先变为 %s、姓名已改而详情后到，不能混用两份数据', async (readable) => {
  const permissions = (allowed: boolean) => (allowed ? ['*'] : editPermissions);
  const contact = (allowed: boolean) => (allowed ? visibleDetail : { ...detail, phone: '' });
  await refreshData(() => {
    client.setQueryData(permissionKey, permissions(!readable));
    client.setQueryData(userQueryKeys.detail(detail.id), contact(!readable));
  });
  await refreshData(() => client.setQueryData(permissionKey, permissions(readable)));
  await inputValue('name', '新姓名');
  await refreshData(() => client.setQueryData(userQueryKeys.detail(detail.id), contact(readable)));
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  vi.mocked(userApi.detail).mockResolvedValue(contact(readable));
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '新姓名', email: undefined, phone: undefined }),
  );
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    contact(readable).email,
  );
});

it('默认角色变更并行刷新详情与权限，获权后编辑再撤权不能恢复旧明文', async () => {
  const refreshRole = async (allowed: boolean) => {
    vi.mocked(getCurrentPermissions).mockResolvedValue(
      allowed ? [...editPermissions, userAccess.permissions.readSensitive] : editPermissions,
    );
    vi.mocked(userApi.detail).mockResolvedValue(allowed ? visibleDetail : detail);
    await act(async () => {
      await Promise.all([
        client.invalidateQueries({ queryKey: userQueryKeys.all }),
        client.invalidateQueries({ queryKey: ['current-user-permissions'] }),
      ]);
      await new Promise((resolve) => setTimeout(resolve, 0));
    });
  };
  await refreshRole(true);
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    visibleDetail.email,
  );
  await inputValue('name', '新姓名');
  await inputValue('email', 'edited@example.invalid');
  await refreshRole(false);
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  // 同一份草稿再次获权也必须遵守已经给出的“不修改联系方式”提示。
  await refreshRole(true);
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ name: '新姓名', email: undefined, phone: undefined }),
  );
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    visibleDetail.email,
  );
});

it('撤权后保存成功但详情刷新失败，释放草稿也不恢复旧明文', async () => {
  await refreshData(() => {
    client.setQueryData(permissionKey, ['*']);
    client.setQueryData(userQueryKeys.detail(detail.id), visibleDetail);
  });
  await inputValue('name', '新姓名');
  await refreshData(() => client.setQueryData(permissionKey, editPermissions));
  vi.mocked(userApi.detail).mockRejectedValueOnce(new Error('网络不可用'));
  await click('保存');
  await refreshData();
  expect(userApi.save).toHaveBeenCalledOnce();
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  expect(container.textContent).toContain('加载失败');
});

it('权限恢复后保存省略邮箱，详情重读失败必须重试，不能恢复未提交的邮箱或旧版本', async () => {
  await refreshData(() => {
    client.setQueryData(permissionKey, ['*']);
    client.setQueryData(userQueryKeys.detail(detail.id), visibleDetail);
  });
  await inputValue('email', 'draft@example.invalid');
  await inputValue('name', '修改姓名');
  await refreshData(() => client.setQueryData(permissionKey, editPermissions));
  await refreshData(() => client.setQueryData(permissionKey, ['*']));
  vi.mocked(userApi.detail)
    .mockRejectedValueOnce(new Error('网络不可用'))
    .mockResolvedValue({ ...visibleDetail, name: '修改姓名', version: 2 });
  await click('保存');
  await refreshData();
  expect(userApi.detail).toHaveBeenCalledOnce();
  expect(userApi.save).toHaveBeenCalledWith(
    expect.objectContaining({ email: undefined, version: 1 }),
  );
  expect(container.querySelector('input[id$="_email"]')).toBeNull();
  expect(container.querySelector('.sm-edit-header')?.hasAttribute('hidden')).toBe(true);
  expect(userApi.save).toHaveBeenCalledOnce();
  await click('重试');
  await refreshData();
  expect(container.querySelector<HTMLInputElement>('input[id$="_email"]')?.value).toBe(
    visibleDetail.email,
  );
  await inputValue('name', '再改姓名');
  await click('保存');
  expect(userApi.save).toHaveBeenLastCalledWith(
    expect.objectContaining({ name: '再改姓名', email: undefined, version: 2 }),
  );
});

it('明文联系方式主动清除后保存必须显式发送空串', async () => {
  await act(async () => {
    client.setQueryData(
      ['current-user-permissions', userAccess.prefix],
      [...editPermissions, userAccess.permissions.readSensitive],
    );
    client.setQueryData(userQueryKeys.detail(detail.id), {
      ...detail,
      canReadSensitive: true,
      phone: '13812341234',
      email: 'user@example.invalid',
    });
  });
  await vi.waitFor(() =>
    expect(container.querySelector<HTMLInputElement>('input[id$="_phone"]')?.disabled).toBe(false),
  );
  await inputValue('phone', '');
  await inputValue('email', '');
  await click('保存');
  expect(userApi.save).toHaveBeenCalledWith(expect.objectContaining({ phone: '', email: '' }));
});

it('任职只查询有效组织候选，停用父组织下的启用部门仍可选', async () => {
  vi.mocked(orgApi.options).mockResolvedValue([
    {
      id: 'child',
      number: '001',
      name: '研发部',
      parentId: 'disabled',
      namePath: '停用公司/研发部',
    },
  ]);
  await click('新增');
  await act(async () =>
    container
      .querySelector<HTMLButtonElement>('.sm-ref-selector-trigger button:last-child')!
      .click(),
  );
  await vi.waitFor(async () => {
    await act(async () => new Promise((resolve) => setTimeout(resolve, 0)));
    expect(document.body.textContent).toContain('停用公司/研发部');
  });
  expect(orgApi.options).toHaveBeenCalledTimes(1);
  expect(document.querySelector<HTMLInputElement>('tr[data-row-key="child"] input')?.disabled).toBe(
    false,
  );
});
