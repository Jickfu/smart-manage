// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { afterEach, expect, it, vi } from 'vitest';
import ListPage from '@/domain/common/page/list/ListPage';
import ManagementDialog from './ManagementDialog';
import TaskMonitorPage from './TaskMonitorPage';
import NoticeList from './notice/NoticeList';

vi.mock('@/domain/common/page/list/ListPage', () => ({ default: vi.fn(() => null) }));
vi.mock('./ManagementDialog', () => ({ default: vi.fn(() => null) }));
vi.mock('./useInstanceLink', () => ({ useInstanceLink: () => vi.fn() }));
vi.mock('@/domain/common/page/access/usePermissionAccess', () => ({
  usePermissionAccess: () => ({ can: () => true }),
}));
vi.mock('@/api/request', () => ({ default: { post: vi.fn() } }));
const source = vi.hoisted(() => ({ page: 1, status: '', revision: 0 }));
vi.mock('@/domain/common/page/list/useListPageQuery', () => ({
  useListPageQuery: () => ({
    records: [{ id: String(source.page), version: source.revision, status: source.status }],
    selectionScope: { key: 'all', total: 2, updatedAt: source.revision, blocked: false },
    query: { isLoading: false },
  }),
}));

afterEach(() => {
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
    } finally {
      act(() => root.unmount());
    }
  },
);
