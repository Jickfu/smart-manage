import { useRef, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Button, Segmented } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PermissionAction } from '@/domain/common/page/access/access';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { getDomainView } from '@/domain/common/registry/domainExtensions';
import { useWorkbenchStore } from '@/stores/workbench';
import { appSolutionApi } from './api';
import { ExecutionRecord } from './ExecutionDialog';
import { InstallDialog } from './InstallDialog';
import { appSolutionAccess } from './permissions';
import { ResultDetails, RunStatus } from './PlanDetails';
import { appSolutionKeys } from './queryKeys';
import type { Installed, Run, Solution, View } from './types';
import { CandidateDialog, CandidateStatus } from './review/CandidateDialog';
import { reviewView } from './review/reviewContext';
import type { Candidate, InstallCandidate, ReviewSource } from './review/types';
import { useSolutionAccess } from './useSolutionAccess';

const permissions = appSolutionAccess.permissions;
const editKey = componentKeys.appSolutionEdit;
const sources = {
  list: 'listPage',
  installed: 'installedPage',
  history: 'historyPage',
  candidates: 'candidatePage',
} as const;
const timeLabels = {
  list: '修改时间',
  installed: '安装时间',
  history: '执行时间',
  candidates: '修改时间',
} as const;
type Row = Solution | Installed | Run | Candidate;

function SolutionTable({
  appNumber,
  application,
  compose,
  clearApplication,
  view,
  changeView,
  openInstall,
  openCandidate,
}: {
  appNumber: string;
  application?: string;
  compose?: PageComponentProps['context'];
  clearApplication: () => void;
  view: View;
  changeView: (view: View) => void;
  openInstall: () => void;
  openCandidate: (id: string) => void;
}) {
  const [execution, setExecution] = useState<string>();
  const access = useSolutionAccess(permissions.list, permissions[view]);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const feedback = useOperationFeedback();
  const page = useListPageQuery<Row>({
    queryKey: [...appSolutionKeys.view(view), { application }],
    queryFn: ({ pageNum, pageSize, keyword }) =>
      appSolutionApi[sources[view]]({ pageNum, pageSize, keyword, application }),
    enabled: access.allowed,
  });
  const error = access.error ?? getBlockingQueryError(page.query);
  const management = view === 'list';
  const history = view === 'history';
  const candidates = view === 'candidates';
  const editMode = access.can(permissions.save) ? OperationType.EDIT : OperationType.VIEW;
  const making =
    management &&
    application &&
    compose &&
    access.allowed &&
    access.can(permissions.catalog) &&
    access.can(permissions.save);
  const create: PermissionAction[] = [];
  if (making && application && compose) {
    const add = (mode: string, label: string, title: string) =>
      create.push({
        key: mode,
        label: <span title={title}>{label}</span>,
        permission: permissions.save,
        onClick: () =>
          openAddNewTab(appNumber, editKey, { ...compose, application, composeMode: mode }),
      });
    add('application', '按应用新建', application);
    if (compose.composeGroup)
      add('group', '按分组新建', compose.composeGroupName ?? compose.composeGroup);
    if (compose.composeKey)
      add('resource', '从所选资源新建', compose.composeName ?? compose.composeKey);
  }
  const columns: ColumnsType<Row> = [
    {
      title: '方案编码',
      dataIndex: 'number',
      width: 180,
      ellipsis: true,
      render: (number: string, row) => {
        if ('version' in row && 'status' in row) {
          const requestId = row.status === 'INSTALLED' ? row.requestId : undefined;
          if (row.status === 'DISCARDED' || (row.status === 'INSTALLED' && !requestId))
            return number;
          if (!access.can(requestId ? permissions.history : permissions.candidateDetail))
            return number;
          return (
            <Button
              type="link"
              size="small"
              title={requestId ? '查看执行记录' : number}
              onClick={() => (requestId ? setExecution(requestId) : openCandidate(row.id))}
            >
              {number}
            </Button>
          );
        }
        return 'id' in row && access.can(permissions.detail) && access.can(permissions.catalog) ? (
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
        );
      },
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
    ...(candidates
      ? [
          {
            title: '核准记录',
            dataIndex: 'status',
            width: 144,
            ellipsis: true,
            render: (status: Candidate['status']) =>
              status === 'APPROVED' ? '已核准，打开复核' : <CandidateStatus status={status} />,
          },
          { title: '修订号', dataIndex: 'version', width: 75, ellipsis: true },
          { title: '核准时间', dataIndex: 'reviewTime', width: 164, ellipsis: true },
        ]
      : []),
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
  if (making && access.can(permissions.detail)) {
    columns.push({
      title: '操作',
      width: 90,
      render: (_, row) =>
        'id' in row && !('status' in row) ? (
          <Button
            type="link"
            size="small"
            onClick={() => openBillTab(appNumber, editKey, row.id, editMode)}
          >
            {row.latest ? '续发' : '继续编辑'}
          </Button>
        ) : null,
    });
  }
  const navigation = (
    <Segmented<View>
      value={view}
      onChange={changeView}
      options={[
        { label: '方案管理', value: 'list' },
        ...(getDomainView(reviewView)
          ? [
              {
                label: '审核候选',
                value: 'candidates' as const,
                disabled: !access.can(permissions.candidates),
              },
            ]
          : []),
        { label: '已安装', value: 'installed', disabled: !access.can(permissions.installed) },
        { label: '执行记录', value: 'history', disabled: !access.can(permissions.history) },
      ]}
    />
  );
  return (
    <>
      <ListPage<Row>
        title="应用方案"
        access={appSolutionAccess}
        loading={access.loading || isInitialQueryPending(page.query)}
        error={error}
        onRetry={access.allowed ? page.onRefresh : access.retry}
        onRefresh={access.allowed ? page.onRefresh : undefined}
        onAddNew={
          management && access.allowed && access.can(permissions.catalog)
            ? () => openAddNewTab(appNumber, editKey, application ? { application } : undefined)
            : undefined
        }
        toolbarContext={navigation}
        toolbarActions={[
          { builtin: 'add' },
          ...create,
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
        quickSearchKeyword={page.keyword}
        filterSummary={
          <ListFilterSummary
            items={[
              ...(application
                ? [
                    {
                      key: 'application',
                      label: '所属应用：' + application,
                      onRemove: () => {
                        clearApplication();
                        page.resetPage();
                      },
                    },
                  ]
                : []),
              ...(page.keyword
                ? [
                    {
                      key: 'keyword',
                      label: '关键词：' + page.keyword,
                      onRemove: () => page.onSearch(''),
                    },
                  ]
                : []),
            ]}
          />
        }
        rowKey={(item) => {
          if ('id' in item) return item.id;
          return 'requestId' in item ? item.requestId : item.number;
        }}
        columns={columns}
        dataSource={access.allowed && !error ? page.records : []}
        expandable={
          management || candidates
            ? undefined
            : {
                expandedRowRender: (item) =>
                  'items' in item && <ResultDetails appNumber={appNumber} data={item} />,
              }
        }
        pageNum={page.pageNum}
        pageSize={page.pageSize}
        onPageChange={page.onPageChange}
        total={page.total}
      />
      {execution && access.allowed && access.can(permissions.history) && (
        <ExecutionRecord
          appNumber={appNumber}
          requestId={execution}
          onClose={() => setExecution(undefined)}
        />
      )}
    </>
  );
}

export default function AppSolutionListPage({ appNumber, context }: PageComponentProps) {
  const client = useQueryClient();
  // 未收到结果时仅在当前页签保留原命令，重新打开仍须向服务端核对候选。
  const retries = useRef(new Map<string, InstallCandidate>());
  const [view, setView] = useState<View>('list');
  const [cleared, setCleared] = useState<string>();
  const application = context?.revision !== cleared ? context?.application : undefined;
  const [installation, setInstallation] = useState<{ fromApplication?: string }>();
  const [source, setSource] = useState<ReviewSource>();
  const access = useSolutionAccess(permissions.list, permissions.plan);
  const [handled, setHandled] = useState<string>();
  if (
    context?.intent === 'compose' &&
    context.revision &&
    context.revision !== handled &&
    !source &&
    !installation
  ) {
    setHandled(context.revision);
    setView('list');
  }
  const installRevision = context?.intent === 'install' ? context.revision : undefined;
  // 每次工作台导航只消费一次，不打断正在核准或重试的安装。
  if (installRevision && installRevision !== handled && !access.loading) {
    setHandled(installRevision);
    if (access.allowed && !source && !installation)
      setInstallation({ fromApplication: context?.fromApplication });
  }
  return (
    <>
      <SolutionTable
        key={[view, context?.revision].join(':')}
        application={application}
        compose={context?.intent === 'compose' && application ? context : undefined}
        clearApplication={() => setCleared(context?.revision)}
        view={view}
        changeView={setView}
        appNumber={appNumber}
        openInstall={() => setInstallation({ fromApplication: application })}
        openCandidate={(id) => setSource({ id, retry: retries.current.get(id) })}
      />
      <InstallDialog
        appNumber={appNumber}
        fromApplication={installation?.fromApplication}
        open={!!installation && access.allowed}
        canInstall={access.allowed && access.can(permissions.install)}
        onReview={
          access.allowed && getDomainView(reviewView) && access.can(permissions.previewCandidate)
            ? setSource
            : undefined
        }
        onClose={() => setInstallation(undefined)}
      />
      {source && (
        <CandidateDialog
          appNumber={appNumber}
          source={source}
          onClose={(retry) => {
            if (retry) {
              retries.current.set(retry.id, retry);
              void client.invalidateQueries({ queryKey: appSolutionKeys.lists() });
            } else if ('id' in source) retries.current.delete(source.id);
            setSource(undefined);
          }}
        />
      )}
    </>
  );
}
