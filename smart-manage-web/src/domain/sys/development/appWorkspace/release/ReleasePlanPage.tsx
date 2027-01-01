import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { backfillIssue } from '../../delivery/evolution';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePlanAccess } from './access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { applicationIdentityFields } from '@/domain/sys/base/app/appFields';
import { useUserStore } from '@/stores/user';
import { appWorkspaceAccess } from '../permissions';
import { releaseApi, releaseKeys } from './api';
import {
  initialSelection,
  mappingIssue,
  modeNames,
  resourceOptions,
  retarget,
  syncEntityTables,
} from './planning';
import { useReleaseMembers } from './ReleaseMembers';
import { PlanStatusTag, ReleaseResult } from './ReleaseResult';
import type { Choice, PlanForm, ReleaseMode } from './types';
import { useReleaseActions } from './useReleaseActions';

const permissions = appWorkspaceAccess.permissions;
const editAccess = {
  prefix: appWorkspaceAccess.prefix,
  permissions: { save: permissions.saveReleasePlan },
};

function targetOf(values: Record<string, unknown>) {
  const domain = values.domain as { number: string } | null;
  return (domain?.number ?? '') + '.' + String(values.number ?? '').trim();
}

export default function ReleasePlanPage(props: PageComponentProps) {
  const user = useUserStore((state) => state.userInfo);
  const subject = [user?.id, user?.currentOrgId];
  return <PlanEditor key={JSON.stringify(subject)} {...props} keys={releaseKeys(subject)} />;
}

function PlanEditor(props: PageComponentProps & { keys: ReturnType<typeof releaseKeys> }) {
  const { billId, keys, operationType, appNumber, tabKey, context } = props;
  const access = usePlanAccess();
  const feedback = useOperationFeedback();
  const { isAddNew, afterSave, exit } = useEditSavePostCommit(props, keys.lists);
  const maySave = access.read && access.save;
  const allowed = access.read && (!isAddNew || maySave);
  const detailQuery = useQuery({
    queryKey: keys.detail(billId ?? ''),
    queryFn: ({ signal }) => releaseApi.open(billId!, signal),
    enabled: allowed && !!billId,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(detailQuery.data);
  const detail = allowed ? snapshot.data : undefined;
  const mode: ReleaseMode = detail?.mode ?? (context?.mode === 'COPY' ? 'COPY' : 'PUBLISH');
  const copy = mode === 'COPY';
  const application = detail?.application ?? context?.application ?? '';
  const catalog = useQuery({
    queryKey: keys.catalog(application, mode),
    queryFn: ({ signal }) => releaseApi.catalog(application, mode, signal),
    enabled: allowed && !!application && (isAddNew || !!detail),
    meta: { errorPresentation: 'local-initial' },
  });
  const error =
    access.error ??
    (!access.loading && !allowed ? createAccessDeniedError('无权访问发布计划') : null) ??
    getBlockingQueryError(detailQuery) ??
    getBlockingQueryError(catalog) ??
    (isAddNew && !application ? new Error('请从应用开发打开发布计划') : null);
  const loading = access.loading || isInitialQueryPending(detailQuery, catalog);
  const ready = allowed && !error && !loading && !!catalog.data && (isAddNew || !!detail);
  const refreshing = detailQuery.isFetching || catalog.isFetching;
  const refresh = () => {
    if (catalog.isEnabled) void catalog.refetch();
    if (detailQuery.isEnabled) void detailQuery.refetch();
  };
  const options = useMemo(() => resourceOptions(catalog.data?.items ?? []), [catalog.data]);
  const [draft, setDraft] = useState<{ items: Choice[]; target: string }>();
  const [revision, setRevision] = useState(0);
  const baseTarget = detail?.target ?? (copy ? application.split('.')[0] + '.' : application);
  const target = draft?.target ?? baseTarget;
  const name = detail?.name ?? context?.appName ?? '';
  const scope = { application, mode, target };
  const form: PlanForm = {
    ...scope,
    name,
    id: detail?.id,
    version: detail?.version,
    items: draft?.items ?? detail?.items ?? initialSelection(scope, options, context?.resource),
  };
  const initialValues = useMemo(() => {
    const [domain, number] = baseTarget.split('.');
    return {
      application,
      name: isAddNew && copy ? '' : name,
      number,
      domain: { number: domain, name: domain },
    };
  }, [application, baseTarget, copy, isAddNew, name]);

  const success = detail?.status === 'SUCCESS';
  const editable = maySave && operationType !== OperationType.VIEW && !success;
  // 只允许按已保存版本预检和执行。编辑过的明细不继承旧计划的预检凭据。
  const permitted = access.canApply(form);
  const synced = !success && ready ? syncEntityTables(form, options, form.items) : undefined;
  const current = ready && permitted && !snapshot.editing && !refreshing ? detail : undefined;
  const permissionIssue = current && backfillIssue(current.steps, access.backfill);
  const executable =
    props.active &&
    current?.status === 'CHECKED' &&
    !current.issues.length &&
    access.execute &&
    !permissionIssue;
  const actions = useReleaseActions(keys, options, detail, executable, !!synced);
  const save = useCommandMutation({
    mutationFn: releaseApi.save,
    onSuccess: async (result) => {
      await actions.accept(result);
      setDraft(undefined);
      await afterSave(result.id, '发布计划已保存');
    },
  });
  const members = useReleaseMembers({
    form,
    options,
    synced,
    replacements: catalog.data?.replacements ?? [],
    catalogRevision: catalog.dataUpdatedAt,
    refresh: () => void catalog.refetch(),
    refreshing,
    change: (items) => {
      snapshot.capture();
      setDraft({ items, target });
      setRevision((value) => value + 1);
    },
  });
  const warning = synced
    ? '来源实体或物理表已变更，请在资源映射中同步实体映射，核对后重新保存计划。'
    : '当前账号缺少计划所需的应用、菜单或资源发布权限，暂不能预检或执行。';
  const executeLabel = copy ? '执行复制' : '执行发布';
  return (
    <EditPage
      key={mode}
      title={detail || isAddNew ? modeNames[mode] : '发布计划'}
      access={editAccess}
      editable={editable && !actions.uncertain}
      operationType={editable ? (operationType ?? OperationType.EDIT) : OperationType.VIEW}
      closeGuard={{ appNumber, tabKey }}
      snapshot={snapshot}
      dirtyRevision={revision}
      initialValues={initialValues}
      loading={loading}
      error={error}
      onRetry={access.error || !allowed ? access.retry : refresh}
      notice={
        ready &&
        !success &&
        (synced || !permitted || permissionIssue) &&
        (maySave || access.execute)
          ? {
              key: synced ? 'release-entities' : 'release-authorization',
              type: 'warning',
              title: permissionIssue ?? warning,
            }
          : undefined
      }
      onExit={exit}
      saving={save.isPending || actions.busy}
      saveBlocked={!ready || !!synced || !!actions.uncertain || (!!detail && !snapshot.editing)}
      onValuesChange={(changed, values) => {
        if (!copy) return;
        if (!('number' in changed || 'domain' in changed)) {
          if (!draft) setDraft({ items: form.items, target });
          return;
        }
        const nextTarget = targetOf(values);
        setDraft({ target: nextTarget, items: retarget(scope, nextTarget, form.items, options) });
      }}
      onSave={async (values) => {
        if (!ready || !editable || synced || actions.uncertain) return false;
        const next = copy
          ? { ...form, target: targetOf(values), name: String(values.name).trim() }
          : form;
        const issue = mappingIssue(next);
        if (issue) {
          feedback.warning(issue);
          return false;
        }
        await save.mutateAsync(next);
      }}
      headerActions={[
        { builtin: 'save' },
        {
          key: 'check',
          label: '预检',
          permission: permissions.saveReleasePlan,
          disabled: !current || !editable || !!actions.uncertain || !!synced,
          onClick: () => {
            if (current) actions.check({ id: current.id, version: current.version });
          },
        },
        {
          key: 'execute',
          label: actions.uncertain ? '重试原请求' : executeLabel,
          permission: permissions.executeRelease,
          disabled: !actions.ready,
          onClick: actions.run,
        },
        {
          key: 'refresh',
          label: '刷新',
          disabled: refreshing || snapshot.editing,
          onClick: refresh,
        },
        { builtin: 'exit' },
      ]}
      sections={[
        {
          ...editFormSection('base', copy ? '目标应用' : '应用信息', [
            { type: 'readonly', dataIndex: 'application', label: copy ? '来源应用' : '应用编码' },
            ...(copy
              ? applicationIdentityFields({ isAddNew: true, workspace: true, byCode: true })
              : [{ type: 'readonly' as const, dataIndex: 'name', label: '应用名称' }]),
          ]),
          extra: () =>
            detail && !snapshot.editing ? <PlanStatusTag status={detail.status} /> : null,
        },
        {
          key: 'result',
          label: success || detail?.status === 'FAILED' ? '执行回执' : '预检结果',
          content: () => (
            <ReleaseResult
              plan={snapshot.editing ? undefined : detail}
              options={options}
              requestId={actions.uncertain?.requestId}
            />
          ),
        },
        ...members,
      ]}
    />
  );
}
