import { useMemo, useState, type Key } from 'react';
import { Flex, Tag } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import EditPage from '@/domain/common/page/edit/EditPage';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { useWorkspaceGroup } from '../appWorkspace/useWorkspaceGroup';
import { appSolutionApi } from './api';
import { DeliveryReview } from './DeliveryReview';
import { useComposition } from './useComposition';
import {
  applicationResources,
  billApplication,
  masterDependencies,
  memberLimit,
  memberSelection,
  selectedResources,
  selectionError,
  type Resource,
} from './members';
import { memberScope, removedPublishedMember, type MemberScope } from './memberScope';
import { appSolutionAccess } from './permissions';
import { appSolutionKeys } from './queryKeys';
import { PublishModal, ReleaseHistory } from './ReleaseHistory';
import { ResourceSelector, ResourceTable } from './ResourceSelector';
import type { Detail, Members } from './types';
import { useDesignCatalog } from './useDesignCatalog';
import { useSolutionAccess } from './useSolutionAccess';

const permissions = appSolutionAccess.permissions;
const empty: Members = { bills: [], rules: [], reports: [], flows: [] };

export default function AppSolutionEditPage(props: PageComponentProps) {
  const { billId, operationType, appNumber, tabKey } = props;
  const access = useSolutionAccess(
    permissions.catalog,
    operationType === OperationType.ADDNEW ? permissions.save : permissions.detail,
  );
  const { can, allowed } = access;
  const feedback = useOperationFeedback();
  const client = useQueryClient();
  const { afterSave, exit, isAddNew, savedWithoutDetail } = useEditSavePostCommit(
    props,
    (id) => [appSolutionKeys.lists(), appSolutionKeys.detail(id)],
    can(permissions.detail),
  );
  const detailQuery = useQuery({
    queryKey: appSolutionKeys.detail(billId ?? ''),
    queryFn: ({ signal }) => appSolutionApi.detail(billId!, signal),
    enabled: allowed && !!billId,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useQuery({
    queryKey: appSolutionKeys.catalog(),
    queryFn: ({ signal }) => appSolutionApi.catalog(signal),
    enabled: allowed,
    meta: { errorPresentation: 'local-initial' },
  });
  const design = useDesignCatalog(allowed);
  const snapshot = useEditSnapshot(detailQuery.data);
  const queryError =
    access.error ??
    getBlockingQueryError(detailQuery) ??
    getBlockingQueryError(catalog) ??
    design.error;
  const queryLoading =
    access.loading || design.loading || isInitialQueryPending(detailQuery, catalog);
  const detail = allowed && !queryError ? snapshot.data : undefined;
  const workspaceApp = isAddNew ? props.context?.application : undefined;
  const initialValues = useMemo(
    () =>
      detail
        ? { number: detail.number, name: detail.name, application: detail.application }
        : { application: workspaceApp },
    [detail, workspaceApp],
  );
  const [chosenApp, setChosenApp] = useState('');
  const [draft, setDraft] = useState<Members>();
  const [selected, setSelected] = useState<Key[]>([]);
  const [revision, setRevision] = useState(0);
  const [publishing, setPublishing] = useState<{ detail: Detail; scope: MemberScope }>();
  const application = detail?.application ?? workspaceApp ?? chosenApp;
  const directory = catalog.data;
  const resources = useMemo(
    () => (directory ? applicationResources(directory, application, detail?.previousVersions) : []),
    [application, directory, detail?.previousVersions],
  );
  const composition = useComposition(
    isAddNew ? props.context : undefined,
    resources,
    allowed && !queryError && !queryLoading && !!directory,
  );
  const error = queryError ?? composition.error;
  const excluded = useMemo(() => {
    const available = new Set(resources.map((item) => item.kind + ':' + item.key));
    return (
      composition.start?.excluded.filter((item) => !available.has(item.kind + ':' + item.key)) ?? []
    );
  }, [composition.start, resources]);
  const loading = queryLoading || composition.loading;
  const members = draft ?? detail ?? composition.start?.members ?? empty;
  const scope = useMemo(
    () => memberScope(selectedResources(resources, members), resources),
    [members, resources],
  );
  const { rows } = scope;
  const masters = rows.filter((item) => item.objectKind === 'MASTER_DATA').length;
  const dependencies = masterDependencies(rows, resources);
  const selectionIssue = selectionError(rows);
  const inactive = new Set(
    rows
      .filter((row) => row.kind === 'BILL' && row.workflowEnabled === false)
      .map((row) => row.key),
  );
  const inactiveFlow = rows.find(
    (row) => row.kind === 'FLOW' && row.source && inactive.has(row.source),
  );
  const approval = rows.filter(
    (row) =>
      row.workflowEnabled && !rows.some((flow) => flow.kind === 'FLOW' && flow.source === row.key),
  );
  const inactiveIssue = inactiveFlow
    ? '流程「' + inactiveFlow.name + '」所属单据未启用审批，请核对后再发布'
    : undefined;
  const approvalIssue = approval.length
    ? '请为审批单据选入已发布流程后再发布方案 · ' + approval.map((row) => row.name).join('、')
    : inactiveIssue;
  const hasFlows = !!members.flows?.length || resources.some((item) => item.kind === 'FLOW');
  const apps = new Set(directory?.bills.map((item) => billApplication(item.key)));
  if (application) apps.add(application);
  const appNames = new Map(
    design.data?.apps.map((item) => [item.domain + '.' + item.app, item.name]),
  );
  const editable = allowed && can(permissions.save) && operationType !== OperationType.VIEW;
  const canDownload = allowed && can(permissions.download);
  function refresh() {
    void catalog.refetch();
    if (detailQuery.isEnabled) void detailQuery.refetch();
    design.refresh();
    composition.retry();
  }
  function changeMembers(value: Members) {
    if (detail) {
      const removed = removedPublishedMember(
        rows,
        selectedResources(resources, value),
        detail.previousVersions,
      );
      if (removed) {
        feedback.warning('「' + removed.name + '」已随方案发布，不能移除');
        return;
      }
    }
    snapshot.capture();
    setDraft(value);
    setRevision((current) => current + 1);
    setSelected([]);
  }
  function replaceFlow(replacement: Resource) {
    // 换版只补齐新增依赖。此前随流程加入的单据或规则可能已单独发布，不自动移除。
    const next = memberSelection(
      rows.map((item) =>
        item.kind === 'FLOW' && item.key === replacement.key ? replacement : item,
      ),
      resources,
    );
    const issue = selectionError(selectedResources(resources, next));
    if (issue) feedback.warning(issue);
    else changeMembers(next);
  }
  function removeSelected() {
    const keep = rows.filter((item) => !selected.includes(item.identity));
    const next = memberSelection(keep, resources);
    if (
      next.bills.length +
        next.rules.length +
        next.reports.length +
        (next.prints?.length ?? 0) +
        (next.flows?.length ?? 0) !==
      keep.length
    ) {
      feedback.warning('成员仍被报表、流程或转换规则使用，请同时移除依赖它的成员');
      return;
    }
    changeMembers(next);
  }
  function addDependencies() {
    if (dependencies.length + rows.length > memberLimit) {
      feedback.warning('加入后超过 ' + memberLimit + ' 项，请在成员选择中分批选择资料');
      return;
    }
    changeMembers({
      ...members,
      bills: [...members.bills, ...dependencies.map((item) => item.key)],
    });
  }
  async function committed(result: Detail, message: string) {
    if (can(permissions.detail)) client.setQueryData(appSolutionKeys.detail(result.id), result);
    setDraft(undefined);
    setSelected([]);
    setPublishing(undefined);
    await afterSave(result.id, message);
  }
  const save = useCommandMutation({
    mutationFn: appSolutionApi.save,
    onSuccess: (result) => committed(result, '方案已保存'),
  });
  const publish = useCommandMutation({
    mutationFn: appSolutionApi.publish,
    onSuccess: async (result) => {
      await committed(result, '方案已发布 ' + result.latest);
      await client.invalidateQueries({
        queryKey: appSolutionKeys.catalog(),
        exact: true,
        refetchType: 'none',
      });
    },
  });
  const busy = save.isPending || publish.isPending;
  const refreshing = catalog.isFetching || detailQuery.isFetching;
  const group = useWorkspaceGroup(isAddNew ? props.context : undefined, busy || !editable);
  const ready = allowed && !loading && !error && (isAddNew || !!detail);
  const mayPublish =
    ready &&
    !!detail &&
    can(permissions.publish) &&
    operationType !== OperationType.VIEW &&
    !snapshot.editing &&
    !selectionIssue &&
    !approvalIssue;
  if (savedWithoutDetail) return null;
  return (
    <>
      <EditPage
        title={detail?.name ?? (isAddNew ? '新增应用方案' : '应用方案')}
        access={appSolutionAccess}
        editable={editable}
        operationType={editable ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
        closeGuard={{ appNumber, tabKey }}
        snapshot={snapshot}
        dirtyRevision={revision}
        initialValues={initialValues}
        loading={loading}
        error={error}
        onRetry={allowed ? refresh : access.retry}
        onExit={exit}
        onValuesChange={(changed) => {
          if ('application' in changed) setChosenApp(String(changed.application ?? ''));
        }}
        saving={busy}
        saveBlocked={!ready}
        onSave={async (values) => {
          const issue = selectionError(rows);
          if (!ready || !editable) return false;
          if (issue) {
            feedback.warning(issue);
            return false;
          }
          await save.mutateAsync({
            id: detail?.id,
            version: detail?.version,
            number: String(values.number),
            name: String(values.name).trim(),
            application: String(values.application),
            workspaceGroupId: group.id,
            bills: members.bills,
            rules: members.rules,
            reports: members.reports,
            ...(members.prints?.length ? { prints: members.prints } : {}),
            flows: members.flows,
          });
        }}
        headerActions={[
          { builtin: 'save' },
          {
            key: 'publish',
            label: '发布版本',
            permission: permissions.publish,
            disabled: !mayPublish || refreshing,
            onClick: () => {
              if (!detail) return;
              // 确认前冻结用户看到的成员版本，后台刷新目录不能替换已确认内容。
              setPublishing({ detail, scope });
            },
          },
          { builtin: 'exit' },
        ]}
        sections={[
          {
            ...editFormSection('base', '基本信息', [
              {
                dataIndex: 'number',
                type: 'text',
                label: '方案编码',
                disabled: !isAddNew,
                rules: [
                  { required: true, message: '请填写方案编码' },
                  {
                    pattern: /^[a-z][a-z0-9_]{0,39}$/,
                    message: '以小写字母开头，限小写字母、数字和下划线，最多40位',
                  },
                ],
              },
              {
                dataIndex: 'name',
                type: 'text',
                label: '方案名称',
                rules: [
                  { required: true, whitespace: true, message: '请填写方案名称' },
                  { max: 80, message: '方案名称不能超过80个字符' },
                ],
              },
              {
                dataIndex: 'application',
                type: 'select',
                label: '所属应用',
                disabled: !isAddNew || !!workspaceApp || !!rows.length,
                placeholder: '请选择所属应用',
                tooltip: workspaceApp
                  ? '已按开发工作台锁定所属应用。'
                  : '仅展示已发布单据或基础资料的应用。未保存时，先移除所有成员可重新选择应用。',
                rules: [{ required: true, message: '请选择所属应用' }],
                options: [...apps].map((key) => ({
                  value: key,
                  label: appNames.has(key) ? appNames.get(key) + '（' + key + '）' : key,
                })),
              },
            ]),
            extra: () => {
              if (!detail) return group.choice;
              return <Tag>{detail.latest ? '已发布 ' + detail.latest : '未发布'}</Tag>;
            },
          },
          {
            key: 'members',
            label: '方案成员',
            notice: {
              key: 'published',
              type: (rows.length && selectionIssue) || approvalIssue ? 'warning' : 'info',
              title:
                rows.length && selectionIssue
                  ? selectionIssue
                  : (approvalIssue ?? '只打包已发布的定义。随方案发布过的成员不能移除。'),
              description:
                [
                  composition.start?.notice ?? '',
                  excluded.length
                    ? '另有 ' + excluded.length + ' 项不在可交付目录，见交付核对。'
                    : '',
                  scope.newer.length ? '未采用新流程版本 ' + scope.newer.join('、') + '。' : '',
                  dependencies.length
                    ? '可加入' +
                      dependencies
                        .slice(0, 3)
                        .map((item) => '「' + item.name + '」')
                        .join('、') +
                      (dependencies.length > 3
                        ? '等 ' + dependencies.length + ' 项依赖资料。'
                        : '。')
                    : '',
                  scope.external.length ? '保留包外依赖时，目标环境须先提供对应资源。' : '',
                  hasFlows ? '每个流程选择一个发布版本，接收方须完成映射与核准。' : '',
                ].join('') || undefined,
            },
            extra: (enabled) => (
              <Flex align="center" gap="small">
                <span>
                  单据 {members.bills.length - masters}　基础资料 {masters}　转换规则{' '}
                  {members.rules.length}
                  {!!(members.reports.length || resources.some((item) => item.kind === 'REPORT')) &&
                    '　报表 ' + members.reports.length}
                  {!!members.prints?.length && '　打印模板 ' + members.prints.length}
                  {hasFlows && '　流程 ' + (members.flows?.length ?? 0)}
                </span>
                {enabled && (
                  <EditSectionActionButton onClick={refresh} loading={refreshing}>
                    刷新目录
                  </EditSectionActionButton>
                )}
                {enabled &&
                  (application ? (
                    <ResourceSelector
                      application={application}
                      version={detail?.version}
                      catalogRevision={catalog.dataUpdatedAt}
                      options={resources}
                      rows={rows}
                      onChange={changeMembers}
                    />
                  ) : (
                    <EditSectionActionButton disabled>选择成员</EditSectionActionButton>
                  ))}
                {enabled && dependencies.length > 0 && (
                  <EditSectionActionButton onClick={addDependencies}>
                    加入依赖资料（{dependencies.length}）
                  </EditSectionActionButton>
                )}
                {enabled && (
                  <EditSectionActionButton disabled={!selected.length} onClick={removeSelected}>
                    移除
                  </EditSectionActionButton>
                )}
              </Flex>
            ),
            content: (enabled) => (
              <ResourceTable
                editable={enabled}
                options={resources}
                rows={rows}
                selected={selected}
                onSelect={setSelected}
                onVersionChange={replaceFlow}
              />
            ),
          },
          ...(application
            ? [
                {
                  key: 'review',
                  label: '交付核对',
                  content: () => (
                    <DeliveryReview
                      editing
                      scope={scope}
                      directory={!!detail?.directory?.owned}
                      excluded={excluded}
                      workspace={detail ? { appNumber, application } : undefined}
                    />
                  ),
                },
              ]
            : []),
          ...(isAddNew
            ? []
            : [
                {
                  key: 'releases',
                  label: '发布历史',
                  content: () => (
                    <ReleaseHistory detail={detail} canDownload={canDownload && !busy} />
                  ),
                },
              ]),
        ]}
      />
      {detail &&
        mayPublish &&
        publishing &&
        publishing.detail.id === detail.id &&
        publishing.detail.version === detail.version && (
          <PublishModal
            appNumber={appNumber}
            detail={publishing.detail}
            scope={publishing.scope}
            busy={busy}
            onClose={() => setPublishing(undefined)}
            onPublish={(params) => publish.mutate(params)}
          />
        )}
    </>
  );
}
