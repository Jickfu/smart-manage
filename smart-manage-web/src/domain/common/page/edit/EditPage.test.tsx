// @vitest-environment jsdom
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { act, useMemo, type ComponentProps } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { Button, Form, Input } from 'antd';
import { onlineManager, QueryClient, QueryClientProvider, useQuery } from '@tanstack/react-query';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import EditPage from './EditPage';
import { useEditSnapshot } from './useEditSnapshot';
import ModalEditPage from './ModalEditPage';
import { EditFormFields } from './EditFormFields';
import { editFormSection } from './editPageSection';
import { OperationType } from '../types';
import { ApiError } from '@/api/ApiError';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';

const mocks = vi.hoisted(() => ({
  feedback: { fromError: vi.fn(), warning: vi.fn() },
  dirty: undefined as { current: boolean } | undefined,
}));
vi.mock('@/domain/common/component/useOperationFeedback', () => ({
  useOperationFeedback: () => mocks.feedback,
}));
vi.mock('../tab/useBeforeCloseGuard', () => ({
  useBeforeCloseGuard: (_app: unknown, _tab: unknown, dirty: { current: boolean }) => {
    mocks.dirty = dirty;
  },
}));

let container: HTMLDivElement;
let root: Root;
let queryClient: QueryClient;
const denied = new ApiError({ source: 'API', message: '无权访问', apiCode: 100403 });
const defaultInitialValues = { name: '原值' };
const sections = [
  {
    key: 'basic',
    label: '基本信息',
    content: () => (
      <Form.Item name="name" label="名称">
        <Input aria-label="名称" />
      </Form.Item>
    ),
  },
];

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  document.body.append(container);
  root = createRoot(container);
  queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  vi.clearAllMocks();
});
afterEach(async () => {
  await act(async () => root.unmount());
  queryClient.clear();
  container.remove();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

async function renderEdit(props: Partial<ComponentProps<typeof EditPage>> = {}) {
  await act(async () =>
    root.render(
      <QueryClientProvider client={queryClient}>
        <EditPage
          title="编辑"
          operationType={OperationType.EDIT}
          sections={sections}
          initialValues={defaultInitialValues}
          {...props}
        />
      </QueryClientProvider>,
    ),
  );
}
async function enterName(value: string) {
  const input = document.querySelector<HTMLInputElement>('input[aria-label="名称"]')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value);
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  return input;
}
async function clickButton(label: string) {
  const button = [...document.querySelectorAll('button')].find(
    (candidate) => candidate.textContent?.replace(/\s/g, '') === label,
  )!;
  expect(button).toBeTruthy();
  await act(async () => button.click());
}

it('数值编辑字段按声明限制范围、精度与步长', async () => {
  await act(async () =>
    root.render(
      <Form initialValues={{ rate: 1 }}>
        <EditFormFields
          fields={[
            {
              type: 'number',
              dataIndex: 'rate',
              label: '比率',
              min: 0,
              max: 5,
              step: 0.25,
              precision: 2,
            },
          ]}
        />
      </Form>,
    ),
  );
  const input = container.querySelector<HTMLInputElement>('input[role="spinbutton"]')!;
  expect(input.getAttribute('aria-valuemin')).toBe('0');
  expect(input.getAttribute('aria-valuemax')).toBe('5');
  expect(input.value).toBe('1.00');
  await act(async () => {
    input.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'ArrowUp', which: 38, keyCode: 38, bubbles: true }),
    );
  });
  expect(input.value).toBe('1.25');
});

describe('edit error ownership and state preservation', () => {
  it('只读主单与侧栏的表单、禁用状态相互独立', async () => {
    await renderEdit({
      operationType: OperationType.VIEW,
      sidePanelLabel: '任务处理',
      sidePanel: (
        <Form name="approval-test">
          <Form.Item name="opinion">
            <Input aria-label="审批意见" />
          </Form.Item>
        </Form>
      ),
    });
    expect(container.querySelector<HTMLInputElement>('input[aria-label="名称"]')!.disabled).toBe(
      true,
    );
    const opinion = container.querySelector<HTMLInputElement>('input[aria-label="审批意见"]')!;
    expect(opinion.disabled).toBe(false);
    expect(opinion.closest('[inert]')).toBeNull();
    expect(opinion.closest('form')).not.toBe(
      container.querySelector('input[aria-label="名称"]')!.closest('form'),
    );
    expect(container.querySelectorAll('form form')).toHaveLength(0);
    expect(container.querySelectorAll('.sm-edit-header')).toHaveLength(1);
    expect(container.querySelector('aside[aria-label="任务处理"]')).not.toBeNull();
  });

  it('主单加载期间侧栏不可经键盘操作，加载完成后可用', async () => {
    const props = { operationType: OperationType.VIEW, sidePanel: <Input aria-label="备注" /> };
    await renderEdit({ ...props, loading: true });
    const input = container.querySelector('input[aria-label="备注"]')!;
    expect(input.closest('[inert]')).not.toBeNull();
    expect(input.closest('.sm-edit-fill-spin-container')).not.toBeNull();
    expect(input.closest('.sm-edit-fill-spin')).not.toBeNull();
    await renderEdit({ ...props, loading: false });
    expect(input.isConnected).toBe(true);
    expect(input.closest('[inert]')).toBeNull();
  });

  it('显式混排保持危险按钮位置，内置保存仍校验并冻结所有操作', async () => {
    let completeSave!: () => void;
    const onSave = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          completeSave = resolve;
        }),
    );
    const onExit = vi.fn();
    await renderEdit({
      onSave,
      onExit,
      headerActions: [
        { key: 'delete', label: '删除', danger: true, onClick: vi.fn() },
        { builtin: 'save' },
        { builtin: 'exit' },
      ],
    });
    const commandButtons = [...container.querySelectorAll<HTMLButtonElement>('button')].filter(
      (button) => ['删除', '保存', '退出'].includes(button.textContent?.replace(/\s/g, '') ?? ''),
    );
    expect(commandButtons.map((button) => button.textContent?.replace(/\s/g, ''))).toEqual([
      '删除',
      '保存',
      '退出',
    ]);
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledWith({ name: '原值' });
    expect(commandButtons.every((button) => button.disabled)).toBe(true);
    await act(async () => completeSave());
    await clickButton('退出');
    expect(onExit).toHaveBeenCalledOnce();
  });

  it('显式空数组隐藏内置操作，只读模式跳过保存引用', async () => {
    const onSave = vi.fn();
    await renderEdit({ onSave, headerActions: [] });
    expect(container.textContent).not.toContain('保存');
    await renderEdit({
      onSave,
      operationType: OperationType.VIEW,
      headerActions: [{ builtin: 'save' }],
    });
    expect(container.textContent).not.toContain('保存');
  });

  it('由领域显式决定已有数据是否可编辑，新增页不受已有状态限制', async () => {
    const onSave = vi.fn();
    await renderEdit({ onSave, editable: false });
    expect(container.textContent).not.toContain('保存');
    expect(container.querySelector('input')?.disabled).toBe(true);

    await renderEdit({ onSave, editable: false, operationType: OperationType.ADDNEW });
    expect(container.textContent?.replace(/\s/g, '')).toContain('保存');
    expect(container.querySelector('input')?.disabled).toBe(false);
  });

  it('新增页保存与提交独立授权，权限全部丢失或切换查看立即只读', async () => {
    const access = {
      prefix: 'orders',
      permissions: { save: 'orders:save', submit: 'orders:submit' },
    };
    const onSave = vi.fn();
    const onSubmit = vi.fn();
    const renderGrants = async (grants: string[], operationType = OperationType.ADDNEW) => {
      queryClient.setQueryData(['current-user-permissions', access.prefix], grants);
      await renderEdit({ access, onSave, onSubmit, operationType });
      return container.querySelector('.sm-edit-header')?.textContent?.replace(/\s/g, '');
    };
    expect(await renderGrants([access.permissions.submit])).toBe('提交');
    const input = await enterName('明细');
    await clickButton('提交');
    expect(onSubmit).toHaveBeenCalledExactlyOnceWith({ name: '明细' });
    expect(await renderGrants([access.permissions.save])).toBe('保存');
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledExactlyOnceWith({ name: '明细' });
    expect(await renderGrants([])).toBe('');
    expect(input.disabled).toBe(true);
    expect(await renderGrants(['*'], OperationType.VIEW)).toBe('');
    expect(input.disabled).toBe(true);
    expect(await renderGrants(['*'], OperationType.EDIT)).toBe('保存提交');
    expect(input.disabled).toBe(false);
  });

  it('自定义引用校验失败只展开其所属卡片，并把焦点移到当前引用框', async () => {
    await renderEdit({
      onSave: vi.fn(),
      sections: [
        ...sections,
        editFormSection('ref', '关联信息', [
          {
            type: 'ref-selector',
            label: '组织',
            dataIndex: 'org',
            rules: [{ required: true, message: '请选择组织' }],
            refSelector: {
              selectorKey: 'edit-org',
              modalTitle: '组织',
              fetchFn: async () => ({ records: [], total: 0 }),
              displayRender: (record) => String(record.name),
              fieldNames: { key: 'id', label: 'name' },
              columns: [{ title: '名称', dataIndex: 'name' }],
            },
          },
        ]),
      ],
    });
    await clickButton('基本信息');
    await clickButton('关联信息');
    await clickButton('保存');
    const field = container.querySelector<HTMLInputElement>('.sm-ref-selector-trigger-input');
    expect(container.querySelectorAll('.ant-collapse-item-active')).toHaveLength(1);
    expect(field?.closest('.ant-collapse-item-active')).not.toBeNull();
    expect(document.activeElement).toBe(field);
  });

  it('focuses the current form error only after the validation freeze is released', async () => {
    const onSave = vi.fn();
    await renderEdit({
      onSave,
      initialValues: { name: '' },
      sections: [
        {
          key: 'required',
          label: '必填',
          content: () => (
            <Form.Item name="name" label="名称" rules={[{ required: true, message: '请输入名称' }]}>
              <Input aria-label="名称" />
            </Form.Item>
          ),
        },
      ],
    });
    await clickButton('必填');
    expect(container.querySelector('.ant-collapse-item-active')).toBeNull();
    await clickButton('保存');
    const input = container.querySelector('input')!;
    expect(input.closest('.ant-collapse-item-active')).not.toBeNull();
    expect(input.closest('[inert]')).toBeNull();
    expect(document.activeElement).toBe(input);
    expect(onSave).not.toHaveBeenCalled();
  });

  it('isolates mounted field labels and keeps identity across tab promotion', async () => {
    const renderTabs = async (tabKey: string) =>
      act(async () =>
        root.render(
          <QueryClientProvider client={queryClient}>
            <div hidden>
              <EditPage title="旧页" sections={sections} operationType={OperationType.EDIT} />
            </div>
            <EditPage
              title="当前页"
              sections={sections}
              operationType={OperationType.EDIT}
              closeGuard={{ appNumber: 'sys', tabKey }}
            />
          </QueryClientProvider>,
        ),
      );
    await renderTabs('temporary');
    const inputs = [...container.querySelectorAll<HTMLInputElement>('input')];
    expect(new Set(inputs.map((input) => input.id)).size).toBe(2);
    const labels = [...container.querySelectorAll('label')];
    labels.forEach((label, index) => expect(label.control).toBe(inputs[index]));
    const currentId = inputs[1]!.id;
    await renderTabs('persisted');
    expect(container.querySelectorAll('input')[1]!.id).toBe(currentId);
  });

  it.each(['success', 'failure'] as const)(
    'freezes all section entry points while saving and restores after %s',
    async (outcome) => {
      let resolveSave!: () => void;
      let rejectSave!: (error: Error) => void;
      const onSave = vi.fn(
        () =>
          new Promise<void>((resolve, reject) => {
            resolveSave = resolve;
            rejectSave = reject;
          }),
      );
      const editableStates: boolean[] = [];
      const editSections = [
        {
          ...sections[0]!,
          content: (editable: boolean) => {
            editableStates.push(editable);
            return (
              <>
                {sections[0]!.content()}
                <input aria-label="自定义字段" />
                <Button disabled={!editable}>明细新增</Button>
              </>
            );
          },
          extra: (editable: boolean) => <Button disabled={!editable}>外部编辑</Button>,
        },
      ];
      await renderEdit({ onSave, sections: editSections });
      const input = await enterName('待保存');
      await clickButton('保存');
      expect(input.disabled).toBe(true);
      expect(input.closest('[inert]')).not.toBeNull();
      expect(editableStates.at(-1)).toBe(false);
      for (const label of ['明细新增', '外部编辑']) {
        const button = [...container.querySelectorAll('button')].find(
          (candidate) => candidate.textContent === label,
        )!;
        expect(button.disabled).toBe(true);
      }
      expect(mocks.dirty?.current).toBe(true);
      if (outcome === 'success') {
        await renderEdit({ onSave, sections: editSections, initialValues: { name: '服务端快照' } });
        await act(async () => resolveSave());
        expect(input.value).toBe('服务端快照');
        expect(mocks.dirty?.current).toBe(false);
      } else {
        await act(async () => rejectSave(new Error('保存失败')));
        expect(input.value).toBe('待保存');
        expect(mocks.dirty?.current).toBe(true);
      }
      expect(input.disabled).toBe(false);
      expect(input.closest('[inert]')).toBeNull();
    },
  );

  it('离线首查冻结空表单，恢复后保留草稿及原版本直到保存成功', async () => {
    const queryKey = ['edit-snapshot'];
    let server = { name: '版本一', version: 1 };
    let failure: Error | undefined;
    const onSave = vi.fn();
    function QueryEditor({ renderCount }: { renderCount: number }) {
      const query = useQuery({
        queryKey,
        retry: false,
        queryFn: async () => {
          if (failure) throw failure;
          return server;
        },
      });
      const snapshot = useEditSnapshot(query.data);
      const initialValues = useMemo(
        () => (snapshot.data ? { name: snapshot.data.name } : undefined),
        [snapshot.data],
      );
      return (
        <EditPage
          title={`编辑${renderCount}`}
          operationType={OperationType.EDIT}
          sections={sections}
          initialValues={initialValues}
          snapshot={snapshot}
          loading={isInitialQueryPending(query)}
          error={getBlockingQueryError(query)}
          onSave={async (values) => {
            onSave({ ...values, version: snapshot.data?.version });
          }}
        />
      );
    }
    const render = async (renderCount: number) =>
      act(async () =>
        root.render(
          <QueryClientProvider client={queryClient}>
            <QueryEditor renderCount={renderCount} />
          </QueryClientProvider>,
        ),
      );
    const settleQuery = async () =>
      act(async () => {
        await new Promise((resolve) => setTimeout(resolve, 0));
      });
    onlineManager.setOnline(false);
    try {
      await render(1);
      const field = container.querySelector<HTMLInputElement>('input[aria-label="名称"]')!;
      expect(field.disabled).toBe(true);
      expect(field.closest('[inert]')).not.toBeNull();
      await clickButton('保存');
      expect(onSave).not.toHaveBeenCalled();
    } finally {
      await act(async () => onlineManager.setOnline(true));
    }
    await settleQuery();
    expect(container.querySelector<HTMLInputElement>('input[aria-label="名称"]')?.value).toBe(
      '版本一',
    );
    const input = await enterName('未保存');
    await render(2);
    expect(input.value).toBe('未保存');
    failure = new ApiError({ source: 'NETWORK', message: '' });
    await act(async () => {
      await queryClient.refetchQueries({ queryKey });
    });
    await settleQuery();
    expect(input.value).toBe('未保存');
    failure = denied;
    await act(async () => {
      await queryClient.refetchQueries({ queryKey });
    });
    await settleQuery();
    expect(input.closest('[hidden][inert]')).not.toBeNull();
    failure = undefined;
    // 服务端返回新对象但内容相同，TanStack structural sharing 保留快照引用。
    server = { ...server };
    await act(async () => {
      await queryClient.refetchQueries({ queryKey });
    });
    await settleQuery();
    expect(input.value).toBe('未保存');
    server = { name: '版本二', version: 2 };
    await act(async () => {
      await queryClient.refetchQueries({ queryKey });
    });
    await settleQuery();
    expect(input.value).toBe('未保存');
    expect(container.textContent).toContain('已发生变化');
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledExactlyOnceWith({ name: '未保存', version: 1 });
    expect(input.value).toBe('版本二');
    expect(container.textContent).not.toContain('已发生变化');
  });

  it('does not consume a new snapshot while blocked', async () => {
    await renderEdit();
    const input = await enterName('未保存');
    const nextValues = { name: '新快照' };
    await renderEdit({ initialValues: nextValues, error: denied });
    expect(input.value).toBe('未保存');
    await renderEdit({ initialValues: nextValues });
    expect(input.value).toBe('新快照');
  });

  it('rehydrates the same cached record after closing and reopening the modal', async () => {
    const renderModal = async (open: boolean, maxColumns?: 4) =>
      act(async () =>
        root.render(
          <QueryClientProvider client={queryClient}>
            <ModalEditPage
              title="编辑"
              maxColumns={maxColumns}
              open={open}
              onClose={() => undefined}
              fields={[{ type: 'text', label: '名称', dataIndex: 'name' }]}
              initialValues={defaultInitialValues}
              onSave={async () => undefined}
            />
          </QueryClientProvider>,
        ),
      );
    await renderModal(true);
    expect(document.querySelector('.sm-edit-fields--max-2')).not.toBeNull();
    expect(document.querySelector<HTMLInputElement>('input')?.value).toBe('原值');
    await renderModal(false);
    await act(async () => {
      await new Promise((resolve) => setTimeout(resolve, 500));
    });
    await renderModal(true, 4);
    expect(document.querySelector('.sm-edit-fields--max-2')).toBeNull();
    expect(document.querySelector<HTMLInputElement>('input')?.value).toBe('原值');
  });

  it('关闭动画未结束就另开一条记录，不沿用上一条记录的草稿或版本', async () => {
    const onSave = vi.fn();
    function Dialog({ open, version }: { open: boolean; version: number }) {
      const detail = useMemo(() => ({ name: '版本' + version, version }), [version]);
      const snapshot = useEditSnapshot(detail);
      return (
        <ModalEditPage
          title="维护"
          open={open}
          fields={[{ type: 'text', label: '姓名', dataIndex: 'name' }]}
          initialValues={snapshot.data}
          snapshot={snapshot}
          onClose={() => undefined}
          onSave={async (values) => onSave(values, snapshot.data?.version)}
        />
      );
    }
    const renderModal = (open: boolean, version: number) =>
      act(async () =>
        root.render(
          <QueryClientProvider client={queryClient}>
            <Dialog open={open} version={version} />
          </QueryClientProvider>,
        ),
      );
    await renderModal(true, 1);
    const field = document.querySelector<HTMLInputElement>('.sm-modal-edit input')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        field,
        '修改',
      );
      field.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await renderModal(false, 1);
    await renderModal(true, 2);
    expect(document.querySelector<HTMLInputElement>('.sm-modal-edit input')?.value).toBe('版本2');
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledExactlyOnceWith({ name: '版本2' }, 2);
  });

  it('keeps dirty input mounted through background failure, denial and retry', async () => {
    const onSave = vi.fn();
    await renderEdit({ onSave });
    const input = await enterName('未保存');
    expect(mocks.dirty?.current).toBe(true);
    await renderEdit({
      onSave,
      initialValues: defaultInitialValues,
      error: getBlockingQueryError({
        data: { name: '原值' },
        error: new ApiError({ source: 'NETWORK', message: '' }),
      }),
    });
    expect(input.value).toBe('未保存');
    await renderEdit({ onSave, error: denied });
    expect(container.querySelector('input')).toBe(input);
    expect(input.closest('[hidden][inert]')).not.toBeNull();
    await clickButton('保存');
    expect(onSave).not.toHaveBeenCalled();
    expect(mocks.dirty?.current).toBe(true);
    await renderEdit({ onSave, initialValues: defaultInitialValues });
    expect(input.closest('[hidden]')).toBeNull();
    expect(input.value).toBe('未保存');
    expect(mocks.dirty?.current).toBe(true);
  });

  it('reports transformValues failure once before entering a mutation', async () => {
    const error = new Error('internal attachment state');
    const onSave = vi.fn();
    await renderEdit({
      onSave,
      transformValues: () => {
        throw error;
      },
    });
    await enterName('修改');
    await clickButton('保存');
    expect(onSave).not.toHaveBeenCalled();
    expect(mocks.feedback.fromError).toHaveBeenCalledExactlyOnceWith(
      error,
      '表单数据组装失败，请检查输入后重试',
    );
    expect(mocks.dirty?.current).toBe(true);
  });

  it('keeps cancellation and mutation failure dirty without duplicate feedback', async () => {
    await renderEdit({ onSave: async () => false });
    await enterName('修改');
    await clickButton('保存');
    expect(mocks.dirty?.current).toBe(true);
    await renderEdit({
      onSave: async () => {
        throw new Error('owned by mutation');
      },
    });
    await clickButton('保存');
    expect(mocks.dirty?.current).toBe(true);
    expect(mocks.feedback.fromError).not.toHaveBeenCalled();
  });

  it('marks a completed save clean without reverting input to stale initial values', async () => {
    const initialValues = { name: '原值' };
    const onSave = vi.fn(async () => undefined);
    await renderEdit({ initialValues, onSave });
    const input = await enterName('已保存的新值');
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledWith({ name: '已保存的新值' });
    expect(input.value).toBe('已保存的新值');
    expect(mocks.dirty?.current).toBe(false);
  });

  it.each(['资源阻断', '只读', '关闭页签', '撤销保存', '撤销提交'])(
    '异步校验结束前发生%s，停止执行原命令',
    async (change) => {
      let finishValidation!: () => void;
      const onSave = vi.fn();
      const onSubmit = vi.fn();
      const access = { prefix: 'test', permissions: { save: 'test:save', submit: 'test:submit' } };
      const permissionKey = ['current-user-permissions', access.prefix];
      queryClient.setQueryData(permissionKey, Object.values(access.permissions));
      const validatedSections = [
        {
          key: 'basic',
          label: '基本信息',
          content: () => (
            <Form.Item
              name="name"
              rules={[
                {
                  validator: () =>
                    new Promise<void>((resolve) => {
                      finishValidation = resolve;
                    }),
                },
              ]}
            >
              <Input />
            </Form.Item>
          ),
        },
      ];
      const props = { onSave, onSubmit, sections: validatedSections, access };
      await renderEdit(props);
      await clickButton(change === '撤销提交' ? '提交' : '保存');
      if (change === '关闭页签') {
        await act(async () => root.render(null));
      } else if (change === '撤销保存' || change === '撤销提交') {
        queryClient.setQueryData(permissionKey, [
          change === '撤销提交' ? access.permissions.save : access.permissions.submit,
        ]);
        await renderEdit(props);
      } else {
        await renderEdit({
          ...props,
          error: change === '资源阻断' ? denied : null,
          editable: change !== '只读',
        });
      }
      await act(async () => finishValidation());
      expect(onSave).not.toHaveBeenCalled();
      expect(onSubmit).not.toHaveBeenCalled();
    },
  );

  it('当前资源阻断时通知外部选择器停止交互，恢复后允许继续使用', async () => {
    const external = vi.fn((editable: boolean) => <Button disabled={!editable}>选择明细</Button>);
    const props = { sections: [{ ...sections[0]!, extra: external }] };
    await renderEdit(props);
    await renderEdit({ ...props, error: denied });
    expect(external).toHaveBeenLastCalledWith(false);
    await renderEdit(props);
    expect(external).toHaveBeenLastCalledWith(true);
  });

  it('附件在途时阻断保存和提交但保留正文交互', async () => {
    const onSave = vi.fn();
    const onSubmit = vi.fn();
    await renderEdit({ onSave, onSubmit, saveBlocked: true });
    await enterName('上传中继续编辑');
    await clickButton('保存');
    await clickButton('提交');
    expect(onSave).not.toHaveBeenCalled();
    expect(onSubmit).not.toHaveBeenCalled();
    await renderEdit({ onSave, onSubmit, saveBlocked: false });
    await clickButton('提交');
    expect(onSubmit).toHaveBeenCalledWith({ name: '上传中继续编辑' });
  });

  it('弹框从异步校验开始冻结字段及取消操作，命令失败后恢复可编辑', async () => {
    let completeValidation!: () => void;
    let rejectSave!: () => void;
    const onSave = vi.fn(
      () =>
        new Promise<void>((_resolve, reject) => {
          rejectSave = reject;
        }),
    );
    const onClose = vi.fn();
    await act(async () =>
      root.render(
        <QueryClientProvider client={queryClient}>
          <ModalEditPage
            title="编辑"
            open
            onClose={onClose}
            initialValues={defaultInitialValues}
            fields={[
              {
                type: 'text',
                label: '名称',
                dataIndex: 'name',
                rules: [
                  {
                    validator: () =>
                      new Promise<void>((resolve) => {
                        completeValidation = resolve;
                      }),
                  },
                ],
              },
            ]}
            onSave={onSave}
          />
        </QueryClientProvider>,
      ),
    );
    await clickButton('保存');
    const input = document.querySelector<HTMLInputElement>('input')!;
    expect(input.disabled).toBe(true);
    expect(input.closest('[inert]')).not.toBeNull();
    await clickButton('取消');
    expect(onClose).not.toHaveBeenCalled();
    await act(async () => completeValidation());
    expect(input.disabled).toBe(true);
    expect(onSave).toHaveBeenCalledWith(defaultInitialValues);
    await act(async () => rejectSave());
    expect(input.disabled).toBe(false);
    expect(input.value).toBe('原值');
  });

  it('维护弹框遇到后台刷新和权限阻断时保留草稿与原版本，恢复后再允许保存', async () => {
    const onSave = vi.fn();
    function Dialog({ version, error }: { version: number; error?: Error }) {
      const detail = useMemo(() => ({ name: '版本' + version, version }), [version]);
      const snapshot = useEditSnapshot(detail);
      return (
        <ModalEditPage
          title="编辑"
          open
          onClose={() => undefined}
          fields={[{ type: 'text', label: '名称', dataIndex: 'name' }]}
          snapshot={snapshot}
          initialValues={snapshot.data}
          onSave={async (values) => {
            onSave(values, snapshot.data?.version);
          }}
          error={error}
        />
      );
    }
    const renderModal = async (version: number, error?: Error) =>
      act(async () =>
        root.render(
          <QueryClientProvider client={queryClient}>
            <Dialog version={version} error={error} />
          </QueryClientProvider>,
        ),
      );
    await renderModal(1);
    const input = document.querySelector<HTMLInputElement>('input')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(
        input,
        '未保存',
      );
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await renderModal(2, denied);
    expect(document.querySelector('input')).toBe(input);
    expect(input.disabled).toBe(true);
    expect(input.closest('[hidden][inert]')).not.toBeNull();
    await clickButton('保存');
    expect(onSave).not.toHaveBeenCalled();
    await renderModal(2);
    expect(input.value).toBe('未保存');
    expect(document.body.textContent).toContain('编辑已发生变化');
    await clickButton('保存');
    expect(onSave).toHaveBeenCalledWith({ name: '未保存' }, 1);
  });
});

describe('通用字段说明', () => {
  it('在标签旁展示调用方问号提示，支持录入、只读和自定义字段且不增加 extra 区域', async () => {
    await act(async () => {
      root.render(
        <Form layout="vertical">
          <EditFormFields
            fields={[
              { label: '录入字段', dataIndex: 'input', type: 'text', tooltip: '调用方提供的说明' },
              { label: '只读字段', dataIndex: 'readonly', type: 'readonly', tooltip: '只读说明' },
              {
                label: '自定义字段',
                dataIndex: 'custom',
                type: 'custom',
                content: '内容',
                tooltip: '自定义说明',
              },
              { label: '普通字段', dataIndex: 'plain', type: 'text' },
            ]}
          />
        </Form>,
      );
    });
    const icons = container.querySelectorAll('.ant-form-item-label .anticon-question-circle');
    expect(icons).toHaveLength(3);
    expect(container.querySelector('.ant-form-item-extra')).toBeNull();
    expect(document.querySelector('[role="tooltip"]')).toBeNull();
    await act(async () => {
      icons[0]!.dispatchEvent(new MouseEvent('mouseover', { bubbles: true }));
      await new Promise((resolve) => setTimeout(resolve, 200));
    });
    expect(document.querySelector('[role="tooltip"]')?.textContent).toBe('调用方提供的说明');
  });
});
