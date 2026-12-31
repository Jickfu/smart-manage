import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Empty, Flex, Segmented, Select, Spin, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useUserStore } from '@/stores/user';
import BillObjectDetailModal from '../billObject/BillObjectDetailModal';
import { appWorkspaceApi } from './api';
import GroupDialog, { type GroupOperation } from './GroupDialog';
import { ALL } from './groups';
import { appWorkspaceAccess } from './permissions';
import RelationsDialog from './RelationsDialog';
import { resourceActions } from './resourceActions';
import { binding, displayVersion, statusColors, statusLabels } from './resourceDisplay';
import { sourceLabels } from '../billObject/types';
import type { ObjectKind, WorkspaceApplication, WorkspaceKind, WorkspaceResource } from './types';
import { kindLabels, useWorkspaceAccess, type WorkspaceAccess } from './useWorkspaceAccess';
import { useWorkspaceBrowser, type WorkspaceBrowser } from './useWorkspaceBrowser';
import WorkspaceGroups from './WorkspaceGroups';
import './workspace.css';

function applicationOptions(catalog: WorkspaceApplication[]) {
  return catalog.map(({ domain, domainName, app, appName }) => ({
    value: domain + '.' + app,
    label: domainName + ' / ' + appName,
    search: [domainName, appName, domain + '.' + app].join(' '),
  }));
}

function resourceNotice(
  browser: WorkspaceBrowser,
  groupNames: Map<string, string>,
): PageNoticeConfig | undefined {
  const { deleted, group, locating, displaced } = browser;
  if (deleted) {
    return {
      key: group,
      type: 'warning',
      title: (
        <>
          当前分组已移除。
          <Button type="link" onClick={() => browser.change({ group: ALL })}>
            查看全部
          </Button>
        </>
      ),
    };
  }
  if (locating && !browser.loading && !browser.selected) {
    return {
      key: locating.resourceId,
      type: 'warning',
      title: '关联资源已移除或当前不可见，请返回原列表。',
    };
  }
  if (displaced) {
    const groupName = displaced.groupId
      ? (groupNames.get(displaced.groupId) ?? '其他分组')
      : '未分组';
    return {
      key: displaced.resourceId,
      title: (
        <>
          原选中记录“{displaced.name}”不在当前结果中，所在分组为{groupName}。
          <Button type="link" onClick={() => browser.locate(displaced)}>
            定位
          </Button>
        </>
      ),
    };
  }
}

const objectColumns: ColumnsType<WorkspaceResource> = [
  {
    title: '对象类型',
    dataIndex: 'objectKind',
    width: 96,
    ellipsis: true,
    render: (value) => (value === 'MASTER_DATA' ? '基础资料' : '单据'),
  },
  {
    title: '定义来源',
    key: 'source',
    width: 96,
    ellipsis: true,
    render: (_value, row) => (row.status === 'CODE' ? sourceLabels.CODE : sourceLabels.METADATA),
  },
];
const conversionColumns: ColumnsType<WorkspaceResource> = [
  {
    title: '源单据',
    dataIndex: 'sourceKey',
    width: 234,
    ellipsis: true,
    render: (key: string, row) => binding(key, row.sourceVersion),
  },
  {
    title: '目标单据',
    dataIndex: 'targetKey',
    width: 234,
    ellipsis: true,
    render: (key: string, row) => binding(key, row.targetVersion),
  },
];
const flowColumns: ColumnsType<WorkspaceResource> = [
  { title: '适用业务', dataIndex: 'businessType', width: 210, ellipsis: true },
];

interface ResourceListProps {
  active: boolean;
  access: WorkspaceAccess;
  scope: readonly unknown[];
  recentKey: readonly unknown[];
  options: ReturnType<typeof applicationOptions>;
  reloadCatalog: () => void;
}

function ResourceList({
  active,
  access,
  scope,
  recentKey,
  options,
  reloadCatalog,
}: ResourceListProps) {
  const [operation, setOperation] = useState<GroupOperation>();
  const [related, setRelated] = useState<WorkspaceResource>();
  const [code, setCode] = useState<WorkspaceResource>();
  const applications = new Map(options.map((item) => [item.value, item.label]));
  const browser = useWorkspaceBrowser({
    active,
    scope,
    recentKey,
    applications,
    kinds: access.kinds,
  });
  const { application, kind, group, groups, selected, locating } = browser;
  const navigation = access.navigation;
  const groupNames = new Map(groups.map((item) => [item.id, item.name]));
  const actions = resourceActions(
    browser,
    access,
    (resource) => setOperation({ type: 'move', resource }),
    setRelated,
  );

  function open(row: WorkspaceResource) {
    browser.select(row.resourceId);
    if (row.status === 'CODE') setCode(row);
    else navigation.open(row);
  }

  const columns: ColumnsType<WorkspaceResource> = [
    {
      title: '编码',
      dataIndex: 'number',
      width: 234,
      ellipsis: true,
      render: (number: string, row) =>
        access.detail(row) ? (
          <Button type="link" size="small" title={number} onClick={() => open(row)}>
            {number}
          </Button>
        ) : (
          number
        ),
    },
    { title: '名称', dataIndex: 'name', ellipsis: true },
    {
      title: '功能分组',
      dataIndex: 'groupId',
      width: 128,
      ellipsis: true,
      render: (groupId?: string) =>
        groupId ? (groupNames.get(groupId) ?? '分组已变更') : '未分组',
    },
    ...(kind === 'BILL' ? objectColumns : []),
    ...(kind === 'RULE' ? conversionColumns : []),
    ...(kind === 'FLOW' ? flowColumns : []),
    {
      title: '状态',
      dataIndex: 'status',
      width: 122,
      ellipsis: true,
      render: (status: WorkspaceResource['status']) => (
        <Tag color={statusColors[status]}>
          {status === 'PUBLISHED' && (kind === 'SOLUTION' || kind === 'FLOW')
            ? '已有发布'
            : statusLabels[status]}
        </Tag>
      ),
    },
    {
      title: kind === 'SOLUTION' || kind === 'FLOW' ? '最新发布版' : '发布版本',
      dataIndex: 'publishedVersion',
      width: 114,
      ellipsis: true,
      render: (_version, row) => displayVersion(row),
    },
    { title: '修改时间', dataIndex: 'updateTime', width: 168, ellipsis: true },
  ];

  function refresh() {
    reloadCatalog();
    void browser.refresh();
  }

  return (
    <>
      <ListPage<WorkspaceResource>
        key={[application, kind, locating?.resourceId].join(':')}
        title="应用开发"
        access={appWorkspaceAccess}
        error={browser.error}
        loading={browser.loading}
        onRetry={refresh}
        onRefresh={refresh}
        toolbarActions={[...actions, { builtin: 'refresh' }]}
        filterSummary={
          <Flex wrap align="center" gap={6}>
            <Select
              aria-label="切换应用"
              className="sm-workspace-application"
              options={options}
              value={application}
              onChange={(value) => browser.change({ application: value })}
              showSearch={{ optionFilterProp: 'search' }}
              popupMatchSelectWidth={340}
            />
            <Segmented<WorkspaceKind>
              value={kind}
              options={access.kinds.map((value) => ({ label: kindLabels[value], value }))}
              onChange={(value) => browser.change({ kind: value })}
            />
            {kind === 'BILL' && !locating && (
              <Select<ObjectKind | 'ALL'>
                aria-label="筛选对象类型"
                value={browser.objectKind ?? 'ALL'}
                options={[
                  { value: 'ALL', label: '全部类型' },
                  { value: 'BILL', label: '单据' },
                  { value: 'MASTER_DATA', label: '基础资料' },
                ]}
                onChange={(value) =>
                  browser.change({ objectKind: value === 'ALL' ? undefined : value })
                }
              />
            )}
            {locating && (
              <Button type="link" size="small" onClick={() => browser.locate(undefined)}>
                返回原列表
              </Button>
            )}
            {browser.keyword && (
              <ListFilterSummary
                items={[
                  {
                    key: 'keyword',
                    label: '关键词：' + browser.keyword,
                    onRemove: () => browser.search(''),
                  },
                ]}
              />
            )}
          </Flex>
        }
        quickSearchPlaceholder="搜索编码或名称"
        quickSearchKeyword={browser.keyword}
        onQuickSearch={locating ? undefined : browser.search}
        treePanel={
          <WorkspaceGroups
            application={application}
            access={access}
            groups={groups}
            search={browser.groupSearchInput}
            selected={group}
            select={(key) => browser.change({ group: key })}
            edit={setOperation}
            deleted={browser.regrouped}
          />
        }
        tableNotice={resourceNotice(browser, groupNames)}
        columns={columns}
        rowKey="resourceId"
        dataSource={browser.rows}
        selectMode="radio"
        selectedRowKeys={selected ? [selected.resourceId] : []}
        onSelectChange={(keys) => browser.select(String(keys[0]))}
        pageNum={browser.pageNum}
        pageSize={browser.pageSize}
        total={browser.total}
        showPagination={!locating}
        onPageChange={browser.onPageChange}
      />
      {!browser.error &&
        operation &&
        (operation.type === 'move' ? access.move : access.saveGroup) && (
          <GroupDialog
            application={application}
            operation={operation}
            groups={groups}
            close={() => setOperation(undefined)}
            complete={async (key) => {
              await browser.regrouped(
                key,
                operation.type === 'move' ? operation.resource.resourceId : undefined,
              );
              setOperation(undefined);
            }}
          />
        )}
      {!browser.error && related && access.relations && access.inspect(related) && (
        <RelationsDialog
          scope={scope}
          access={access}
          applications={applications}
          resource={related}
          close={() => setRelated(undefined)}
          locate={(row) => {
            setRelated(undefined);
            browser.locate(row);
          }}
        />
      )}
      {!browser.error && code && access.detail(code) && (
        <BillObjectDetailModal
          object={{
            objectKey: code.number,
            name: code.name,
            version: Number(code.publishedVersion),
          }}
          onClose={() => setCode(undefined)}
        />
      )}
    </>
  );
}

export default function AppWorkspacePage({ appNumber, active }: PageComponentProps) {
  const user = useUserStore((state) => state.userInfo);
  const access = useWorkspaceAccess(appNumber);
  const root = ['sys', 'development', 'appWorkspace', user?.id, user?.currentOrgId];
  const scope = [...root, ...access.scope];
  const catalog = useQuery({
    queryKey: [...scope, 'catalog'],
    queryFn: ({ signal }) => appWorkspaceApi.catalog(signal),
    enabled: active && !access.error && !access.loading,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = access.error ?? getBlockingQueryError(catalog);
  const reloadCatalog = () => void catalog.refetch();
  if (error)
    return (
      <RequestErrorState error={error} onRetry={access.error ? access.retry : reloadCatalog} />
    );
  if (access.loading || isInitialQueryPending(catalog)) return <Spin />;
  if (!catalog.data?.length) return <Empty description="暂无可开发的应用" />;
  const options = applicationOptions(catalog.data);
  return (
    <ResourceList
      key={JSON.stringify([scope, options.map((option) => option.value)])}
      active={active}
      scope={scope}
      access={access}
      recentKey={[...root, 'recent']}
      options={options}
      reloadCatalog={reloadCatalog}
    />
  );
}
