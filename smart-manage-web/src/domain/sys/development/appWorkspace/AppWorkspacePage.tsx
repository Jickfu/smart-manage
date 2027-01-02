import { Activity, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Button, Empty, Flex, Segmented, Select, Spin, Tag } from 'antd';
import type { ColumnsType } from 'antd/es/table';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import ListFilterSummary from '@/domain/common/page/list/ListFilterSummary';
import ListPage from '@/domain/common/page/list/ListPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useUserStore } from '@/stores/user';
import BillObjectDetailModal from '../billObject/BillObjectDetailModal';
import FieldAccessDialog from '../billDesign/FieldAccessDialog';
import TemplatesActions from '../billDesign/TemplatesActions';
import ReleasePlanList from './release/ReleasePlanList';
import { appWorkspaceApi } from './api';
import GroupDialog, { type GroupOperation } from './GroupDialog';
import { ALL, UNGROUPED } from './groups';
import { appWorkspaceAccess } from './permissions';
import RelationsDialog from './RelationsDialog';
import { resourceActions } from './resourceActions';
import { binding, displayVersion, statusColors, statusLabels } from './resourceDisplay';
import { sourceLabels } from '../billObject/types';
import type { ObjectKind, WorkspaceApplication, WorkspaceKind, WorkspaceResource } from './types';
import { kindLabels, useWorkspaceAccess, type WorkspaceAccess } from './useWorkspaceAccess';
import { useWorkspaceBrowser, type WorkspaceBrowser } from './useWorkspaceBrowser';
import { useWorkspaceLocation, type WorkspaceLocation } from './useWorkspaceLocation';
import WorkspaceGroups from './WorkspaceGroups';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useBeforeCloseGuard } from '@/domain/common/page/tab/useBeforeCloseGuard';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import WorkspaceReadiness from './WorkspaceReadiness';
import WorkspaceInsight from './WorkspaceInsight';
import WorkspaceApplicationActions from './WorkspaceApplicationActions';
import WorkspaceMenus from './WorkspaceMenus';
import WorkspaceReportEditor from './report/WorkspaceReportEditor';
import type { LocalMenuDraft } from './useMenuCompilation';
import { workspaceRoot } from './queryKeys';
import './workspace.css';

type WorkspaceSection = 'resources' | 'menus' | 'versions' | 'plugins' | 'readiness' | 'plans';

function applicationOptions(catalog: WorkspaceApplication[]) {
  return catalog.map((item) => {
    const { domain, domainName, app, appName } = item;
    return {
      item,
      value: domain + '.' + app,
      label: domainName + ' / ' + appName,
      search: [domainName, appName, domain + '.' + app].join(' '),
    };
  });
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
const sourceColumns: ColumnsType<WorkspaceResource> = [
  {
    title: '源单据',
    dataIndex: 'sourceKey',
    width: 234,
    ellipsis: true,
    render: (key: string, row) => binding(key, row.sourceVersion),
  },
];
const targetColumns: ColumnsType<WorkspaceResource> = [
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
  draft?: LocalMenuDraft;
  onDraft: (draft?: LocalMenuDraft) => void;
  pending: boolean;
  setPending: (pending: boolean) => void;
  readinessRequest: WorkspaceLocation;
}

function ResourceList({
  active,
  access,
  scope,
  recentKey,
  options,
  reloadCatalog,
  draft,
  onDraft,
  pending,
  setPending,
  readinessRequest,
}: ResourceListProps) {
  const [operation, setOperation] = useState<GroupOperation>();
  const [related, setRelated] = useState<WorkspaceResource>();
  const [accessTarget, setAccessTarget] = useState<WorkspaceResource>();
  const [code, setCode] = useState<WorkspaceResource>();
  const applications = new Map(options.map((item) => [item.value, item.label]));
  const browser = useWorkspaceBrowser({
    active,
    scope,
    recentKey,
    applications,
    initialApplication: draft?.application,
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
    setAccessTarget,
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
    ...(kind === 'RULE' || kind === 'REPORT' ? sourceColumns : []),
    ...(kind === 'RULE' ? targetColumns : []),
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

  const [section, setSection] = useState<WorkspaceSection>(draft ? 'menus' : 'resources');
  const confirm = useOperationConfirm();
  function leave(next: () => void) {
    if (pending) return;
    if (!draft) {
      next();
      return;
    }
    void confirm({
      type: 'warning',
      title: '放弃本次编排修改？',
      description: '切换后将丢失尚未保存的菜单修改。已保存的草稿保持不变。',
      confirmText: '放弃修改',
      onConfirm: () => {
        onDraft();
        next();
      },
    });
  }
  const current = options.find((option) => option.value === application)!.item;
  const [readinessVisited, setReadinessVisited] = useState(false);
  const feedback = useOperationFeedback();
  function selectSection(value: WorkspaceSection) {
    if (value === 'readiness') setReadinessVisited(true);
    setSection(value);
  }
  useWorkspaceLocation(readinessRequest, (target) => {
    if (draft || pending || navigation.editor) {
      feedback.warning('请先完成当前编辑，再从方案执行结果打开投用检查');
      return;
    }
    if (!access.readiness || !applications.has(target)) {
      feedback.warning('目标应用或投用检查已不可用，请核对应用目录和权限');
      return;
    }
    if (application !== target) browser.change({ application: target });
    selectSection('readiness');
  });
  const sectionOptions: { label: string; value: WorkspaceSection }[] = [
    { label: '资源', value: 'resources' },
  ];
  if (access.menus) sectionOptions.push({ label: '菜单编排', value: 'menus' });
  if (access.relations) sectionOptions.push({ label: '版本与影响', value: 'versions' });
  if (access.plans) sectionOptions.push({ label: '发布计划', value: 'plans' });
  if (access.relations) sectionOptions.push({ label: '插件与脚本', value: 'plugins' });
  if (access.readiness) sectionOptions.push({ label: '投用检查', value: 'readiness' });
  const view = sectionOptions.some((item) => item.value === section) ? section : 'resources';
  return (
    <div className="sm-app-workspace">
      <div className="sm-workspace-header">
        <Select
          aria-label="切换应用"
          className="sm-workspace-application"
          options={options}
          value={application}
          disabled={pending}
          onChange={(value) => leave(() => browser.change({ application: value }))}
          showSearch={{ optionFilterProp: 'search' }}
          popupMatchSelectWidth={340}
        />
        <Tag color={current.enabled ? 'green' : current.launched ? 'default' : 'blue'}>
          {current.enabled ? '已上线' : current.launched ? '已下线' : '开发中'}
        </Tag>
        <Segmented<WorkspaceSection>
          value={view}
          options={sectionOptions}
          disabled={pending}
          onChange={(value) => leave(() => selectSection(value))}
        />
        <WorkspaceApplicationActions
          current={current}
          group={view === 'resources' && !locating && !browser.deleted ? group : undefined}
          groupName={group === UNGROUPED ? '未分组' : groupNames.get(group)}
          selected={view === 'resources' ? selected : undefined}
          access={access}
          recentKey={recentKey}
          disabled={pending || !!draft}
        />
      </div>
      {access.readiness && readinessVisited && (
        <Activity mode={view === 'readiness' ? 'visible' : 'hidden'}>
          <WorkspaceReadiness
            key={application}
            application={application}
            active={active && view === 'readiness'}
            scope={scope}
            openSection={setSection}
            access={access}
          />
        </Activity>
      )}
      {view === 'readiness' ? null : view === 'menus' ? (
        <WorkspaceMenus
          key={application}
          scope={scope}
          application={application}
          current={current}
          access={access}
          active={active}
          draft={draft}
          onDraft={onDraft}
          onPending={setPending}
        />
      ) : view === 'plans' ? (
        <ReleasePlanList
          key={application}
          application={application}
          appName={current.appName}
          access={access}
          active={active}
        />
      ) : view === 'versions' || view === 'plugins' ? (
        <WorkspaceInsight
          key={application}
          mode={view}
          scope={scope}
          active={active}
          access={access}
          application={application}
          selected={selected}
          publish={
            access.savePlan
              ? (row) => navigation.newPlan(application, 'PUBLISH', current.appName, row)
              : undefined
          }
          locate={(row) => {
            setSection('resources');
            browser.locate(row);
          }}
        />
      ) : (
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
            toolbarContext={
              <Flex wrap align="center" gap={8}>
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
              </Flex>
            }
            toolbarExtra={
              kind === 'BILL' &&
              !locating &&
              access.designDetail && (
                <TemplatesActions
                  application={application}
                  disabled={browser.loading || !!browser.deleted}
                  onCreated={navigation.openDesign}
                  workspaceGroupId={access.move ? browser.groupId : undefined}
                  objectKind={browser.objectKind}
                />
              )
            }
            filterSummary={
              browser.keyword && (
                <ListFilterSummary
                  items={[
                    {
                      key: 'keyword',
                      label: '关键词：' + browser.keyword,
                      onRemove: () => browser.search(''),
                    },
                  ]}
                />
              )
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
          {!browser.error && accessTarget && access.fieldAccess && (
            <FieldAccessDialog
              objectKey={accessTarget.number}
              name={accessTarget.name}
              canSave={access.saveFieldAccess}
              close={() => setAccessTarget(undefined)}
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
      )}
    </div>
  );
}

export default function AppWorkspacePage(props: PageComponentProps) {
  const user = useUserStore((state) => state.userInfo);
  const access = useWorkspaceAccess(props.appNumber);
  const root = [...workspaceRoot, user?.id, user?.currentOrgId];
  const scope = [...root, ...access.scope];
  return (
    <Catalog
      key={JSON.stringify(root)}
      {...props}
      scope={scope}
      access={access}
      recentKey={[...root, 'recent']}
    />
  );
}

function Catalog({
  appNumber,
  active,
  context,
  tabKey,
  scope,
  access,
  recentKey,
}: PageComponentProps & Pick<ResourceListProps, 'scope' | 'access' | 'recentKey'>) {
  // 权限或目录查询阻断时会卸载编辑区。仅在本页当前身份下保留整份未保存编排及原版本。
  const [draft, setDraft] = useState<LocalMenuDraft>();
  const [pending, setPending] = useState(false);
  const handledRef = useRef<string | undefined>(undefined);
  const { editor, closeEditor } = access.navigation;
  const [editing, setEditing] = useState(false);
  useBeforeCloseGuard(appNumber, tabKey, !!draft || pending || editing);
  const catalog = useQuery({
    queryKey: [...scope, 'catalog'],
    queryFn: ({ signal }) => appWorkspaceApi.catalog(signal),
    enabled: active && !access.error && !access.loading,
    meta: { errorPresentation: 'local-initial' },
  });
  // 目录增删或重排会重建工作台。正在编排时固定应用集合，避免后台刷新丢失本地变更。
  const snapshot = useEditSnapshot(catalog.data);
  const error = getBlockingQueryError(catalog);
  const reloadCatalog = () => void catalog.refetch();
  if (access.error) return <RequestErrorState error={access.error} onRetry={access.retry} />;
  if (access.loading) return <Spin />;
  if (error) return <RequestErrorState error={error} onRetry={reloadCatalog} />;
  if (isInitialQueryPending(catalog)) return <Spin />;
  const applications = draft && access.menus ? snapshot.data : catalog.data;
  if (!applications?.length)
    return (
      <Empty description="暂无可开发的应用">
        <WorkspaceApplicationActions access={access} recentKey={recentKey} disabled={false} />
      </Empty>
    );
  const options = applicationOptions(applications);
  // 安装会刷新应用目录。等待当前目录落地后再定位，列表重建或普通页签激活不能重放旧请求。
  const revision =
    active && !catalog.isFetching && context?.intent === 'readiness' ? context.revision : undefined;
  return (
    <>
      {editor && options.some((option) => option.value === editor.application) && (
        <WorkspaceReportEditor
          editor={editor}
          active={active}
          access={access.reports}
          scope={scope}
          onEditing={setEditing}
          onClose={closeEditor}
        />
      )}
      <ResourceList
        key={JSON.stringify([scope, options.map((option) => option.value)])}
        readinessRequest={{ revision, target: context?.application, handledRef }}
        active={active}
        scope={scope}
        access={access}
        recentKey={recentKey}
        draft={access.menus ? draft : undefined}
        onDraft={(next) => {
          if (next) snapshot.capture();
          else snapshot.release();
          setDraft(next);
        }}
        pending={pending}
        setPending={setPending}
        options={options}
        reloadCatalog={reloadCatalog}
      />
    </>
  );
}
