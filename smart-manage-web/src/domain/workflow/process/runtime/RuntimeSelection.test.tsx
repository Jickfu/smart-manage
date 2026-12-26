// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, expect, it, vi } from 'vitest';
import { useQuery } from '@tanstack/react-query';
import EditPage from '@/domain/common/page/edit/EditPage';
import ListPage from '@/domain/common/page/list/ListPage';
import InstanceDetailPage from './InstanceDetailPage';
import ManagementDialog from './ManagementDialog';
import TaskMonitorPage from './TaskMonitorPage';
import NoticeList from './notice/NoticeList';

vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('@/domain/common/page/edit/EditPage', () => ({ default: vi.fn(() => null) }));
vi.mock('./RuntimeGraph', () => ({ default: vi.fn(() => null) }));
vi.mock('@tanstack/react-query', async (importOriginal) => ({
  ...(await importOriginal<typeof import('@tanstack/react-query')>()),
  useQuery: vi.fn(),
}));
vi.mock('./ManagementDialog', () => ({ default: vi.fn(() => null) }));
vi.mock('./useInstanceLink', () => ({ useInstanceLink: () => vi.fn() }));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => source.allowed }),
}));
vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
const source = vi.hoisted(() => ({
  page: 1,
  status: '',
  revision: 0,
  blocked: false,
  allowed: true,
}));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records: [{ id: String(source.page), version: source.revision, status: source.status }],
    selectionScope: { key: 'all', total: 2, updatedAt: source.revision, blocked: source.blocked },
    query: { isLoading: false, error: source.blocked ? new Error('加载失败') : null },
  }),
}));

afterEach(() => {
  Object.assign(source, { blocked: false, allowed: true });
  vi.clearAllMocks();
  vi.unstubAllGlobals();
});

it.each([
  { Page: TaskMonitorPage, command: 'reassign', available: 'TODO', finished: 'DONE' },
  { Page: NoticeList, command: 'retry', available: 'FAILED', finished: 'SENT' },
])(
  '跨页 $command 只允许单条有效记录，并按已选版本打开确认',
  ({ Page, command, available, finished }) => {
    vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
    const root = createRoot(document.createElement('div'));
    const list = () => vi.mocked(ListPage).mock.lastCall![0];
    const action = () => {
      const item = list().toolbarActions!.find((entry) => entry.key === command);
      if (!item?.key) throw new Error('缺少运行管理命令');
      return item;
    };
    const render = (page: number, status = available) => {
      Object.assign(source, { page, status, revision: source.revision + 1 });
      act(() =>
        root.render(
          <Page
            appNumber="workflow"
            tabKey={command}
            componentKey={command}
            title={command}
            active
          />,
        ),
      );
    };
    const select = (ids: string[]) => act(() => list().onSelectChange!(ids));
    try {
      render(1);
      const version = source.revision;
      expect(list().selectMode).toBe('checkbox');
      expect(action().disabled).toBe(true);
      select(['1']);
      render(2);
      expect(action().disabled).toBe(false);
      select(['1', '2']);
      expect(action().disabled).toBe(true);
      select(['1']);
      act(() => {
        action().onClick();
      });
      const dialog = vi.mocked(ManagementDialog).mock.lastCall![0];
      expect(dialog.target).toMatchObject({ action: command, record: { id: '1', version } });
      act(() => dialog.onClose());
      expect(list().selectedRowKeys).toEqual([]);
      select(['2']);
      render(2, finished);
      expect(action().disabled).toBe(true);
      render(2);
      select(['2']);
      act(() => action().onClick());
      source.blocked = true;
      render(2);
      vi.mocked(ManagementDialog).mockClear();
      source.blocked = false;
      render(2, finished);
      expect(list().selectedRowKeys).toEqual([]);
      expect(ManagementDialog).not.toHaveBeenCalled();
      render(2);
      select(['2']);
      act(() => action().onClick());
      expect(ManagementDialog).toHaveBeenCalled();
      source.allowed = false;
      render(2);
      vi.mocked(ManagementDialog).mockClear();
      source.allowed = true;
      render(2);
      expect(list().selectedRowKeys).toEqual([]);
      expect(ManagementDialog).not.toHaveBeenCalled();
    } finally {
      act(() => root.unmount());
    }
  },
);

function renderInstance(root: ReturnType<typeof createRoot>) {
  act(() =>
    root.render(
      <InstanceDetailPage
        appNumber="workflow"
        tabKey="instance"
        componentKey="instance"
        title="流程实例"
        active
        billId="8"
      />,
    ),
  );
}

it('实例详情用冻结的方案标识和修订号定位历史，修订号零与实例版本分开', () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const root = createRoot(document.createElement('div'));
  vi.mocked(useQuery).mockReturnValue({
    error: null,
    data: { id: '8', version: 3, bindingId: '101', bindingRevision: 0, status: 'ENDED', logs: [] },
  } as ReturnType<typeof useQuery>);
  try {
    renderInstance(root);
    const page = vi.mocked(EditPage).mock.lastCall![0];
    expect(page.initialValues).toMatchObject({ bindingId: '101', bindingRevision: 0 });
    expect(page.sections.find((section) => section.key === 'basic')?.content(false)).toMatchObject({
      props: {
        fields: expect.arrayContaining([
          { type: 'readonly', label: '方案标识', dataIndex: 'bindingId' },
          { type: 'readonly', label: '方案修订号', dataIndex: 'bindingRevision' },
        ]),
      },
    });
  } finally {
    act(() => root.unmount());
  }
});

it('实例详情被阻断后恢复不会重新打开旧的挂起操作', () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const root = createRoot(document.createElement('div'));
  const render = (blocked: boolean, version: number) => {
    vi.mocked(useQuery).mockReturnValue({
      error: blocked ? new Error('加载失败') : null,
      data: blocked ? undefined : { id: '8', version, status: 'RUNNING', logs: [] },
    } as ReturnType<typeof useQuery>);
    renderInstance(root);
  };
  try {
    render(false, 1);
    const suspend = vi
      .mocked(EditPage)
      .mock.lastCall![0].headerActions!.find((action) => action.key === 'suspend');
    if (!suspend?.key) throw new Error('缺少挂起操作');
    act(() => {
      suspend.onClick();
    });
    expect(ManagementDialog).toHaveBeenCalled();
    render(true, 1);
    vi.mocked(ManagementDialog).mockClear();
    render(false, 2);
    expect(ManagementDialog).not.toHaveBeenCalled();
  } finally {
    act(() => root.unmount());
  }
});
