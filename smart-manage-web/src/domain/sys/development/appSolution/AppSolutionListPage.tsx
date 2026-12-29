import { useState } from 'react';
import { Button, Segmented } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useWorkbenchStore } from '@/stores/workbench';
import { appSolutionApi } from './api';
import { InstallDialog } from './InstallDialog';
import { appSolutionAccess } from './permissions';
import { ResultDetails, RunStatus } from './PlanDetails';
import { appSolutionKeys } from './queryKeys';
import type { Installed, Run, Solution, View } from './types';
import { useSolutionAccess } from './useSolutionAccess';

const permissions = appSolutionAccess.permissions;
const editKey = componentKeys.appSolutionEdit;
const sources = { list: 'listPage', installed: 'installedPage', history: 'historyPage' } as const;
const timeLabels = { list: '修改时间', installed: '安装时间', history: '执行时间' } as const;
type Row = Solution | Installed | Run;

function SolutionTable({
  appNumber,
  view,
  changeView,
  openInstall,
}: {
  appNumber: string;
  view: View;
  changeView: (view: View) => void;
  openInstall: () => void;
}) {
  const access = useSolutionAccess(permissions.list, permissions[view]);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const feedback = useOperationFeedback();
  const page = useListPageQuery<Row>({
    queryKey: appSolutionKeys.view(view),
    queryFn: ({ pageNum, pageSize, keyword }) =>
      appSolutionApi[sources[view]]({ pageNum, pageSize, keyword }),
    enabled: access.allowed,
  });
  const error = access.error ?? getBlockingQueryError(page.query);
  const management = view === 'list';
  const history = view === 'history';
  const editMode = access.can(permissions.save) ? OperationType.EDIT : OperationType.VIEW;
  const columns: ColumnsType<Row> = [
    {
      title: '方案编码',
      dataIndex: 'number',
      width: 180,
      ellipsis: true,
      render: (number: string, row) =>
        'id' in row && access.can(permissions.detail) && access.can(permissions.catalog) ? (
          <Button
            type="link"
            size="small"
            title={number}
            onClick={() => openBillTab(appNumber, editKey, row.id, editMode)}
          >
            {number}
          </Button>
        ) : (
          number
        ),
    },
    { title: '方案名称', dataIndex: 'name', ellipsis: true },
    { title: '所属应用', dataIndex: 'application', width: 185, ellipsis: true },
    {
      title: management ? '最新发布版' : '方案版本',
      dataIndex: management ? 'latest' : 'release',
      width: 136,
      ellipsis: true,
      render: (value?: string) => value || '未发布',
    },
    ...(history
      ? [
          {
            title: '执行状态',
            dataIndex: 'status',
            width: 108,
            ellipsis: true,
            render: (status: Run['status']) => <RunStatus status={status} />,
          },
          { title: '执行摘要', dataIndex: 'message', width: 200, ellipsis: true },
          { title: '请求号', dataIndex: 'requestId', width: 172, ellipsis: true },
        ]
      : []),
    {
      title: timeLabels[view],
      dataIndex: history ? 'createTime' : 'updateTime',
      width: 190,
      ellipsis: true,
    },
  ];
  const navigation = (
    <Segmented<View>
      value={view}
      onChange={changeView}
      options={[
        { label: '方案管理', value: 'list' },
        { label: '已安装', value: 'installed', disabled: !access.can(permissions.installed) },
        { label: '执行记录', value: 'history', disabled: !access.can(permissions.history) },
      ]}
    />
  );
  return (
    <>
      {error && navigation}
      <ListPage<Row>
        title="应用方案"
        access={appSolutionAccess}
        loading={access.loading || isInitialQueryPending(page.query)}
        error={error}
        onRetry={access.allowed ? page.onRefresh : access.retry}
        onRefresh={access.allowed ? page.onRefresh : undefined}
        onAddNew={
          management && access.allowed && access.can(permissions.catalog)
            ? () => openAddNewTab(appNumber, editKey)
            : undefined
        }
        toolbarExtra={navigation}
        toolbarActions={[
          { builtin: 'add' },
          {
            key: 'import',
            label: '导入方案包',
            permission: permissions.plan,
            disabled: !access.allowed,
            onClick: openInstall,
          },
          { builtin: 'refresh' },
        ]}
        onQuickSearch={(value) => {
          if (value.length > 80) feedback.warning('搜索关键词不能超过 80 个字符');
          else page.onSearch(value);
        }}
        quickSearchPlaceholder={history ? '搜索编码、名称或请求号' : '搜索方案编码或名称'}
        filterSummary={page.keyword ? '关键词：' + page.keyword : undefined}
        rowKey={(item) => {
          if ('id' in item) return item.id;
          return 'requestId' in item ? item.requestId : item.number;
        }}
        columns={columns}
        dataSource={access.allowed && !error ? page.records : []}
        expandable={
          management
            ? undefined
            : {
                expandedRowRender: (item) => 'items' in item && <ResultDetails data={item} />,
              }
        }
        pageNum={page.pageNum}
        pageSize={page.pageSize}
        onPageChange={page.onPageChange}
        total={page.total}
      />
    </>
  );
}

export default function AppSolutionListPage({ appNumber }: PageComponentProps) {
  const [view, setView] = useState<View>('list');
  const [open, setOpen] = useState(false);
  const access = useSolutionAccess(permissions.list, permissions.plan);
  return (
    <>
      <SolutionTable
        key={view}
        view={view}
        changeView={setView}
        appNumber={appNumber}
        openInstall={() => setOpen(true)}
      />
      {access.allowed && (
        <InstallDialog
          open={open}
          canInstall={access.can(permissions.install)}
          onClose={() => setOpen(false)}
        />
      )}
    </>
  );
}
