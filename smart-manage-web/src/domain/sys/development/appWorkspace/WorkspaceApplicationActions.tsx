import { useMemo, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { PermissionActions } from '@/domain/common/page/access/PermissionActions';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import ModalEditPage from '@/domain/common/page/edit/ModalEditPage';
import { syncOpenedAppName } from '@/services/navigationService';
import { appApi } from '../../base/app/api';
import { appFields, appValues } from '../../base/app/appFields';
import { appEnabledKeys, appSaveKeys, refreshAppQueries } from '../../base/app/appMutationKeys';
import { appAccess } from '../../base/app/permissions';
import { appQueryKeys } from '../../base/app/queryKeys';
import { appWorkspaceApi } from './api';
import { ALL } from './groups';
import type { WorkspaceApplication, WorkspaceResource } from './types';
import type { WorkspaceAccess } from './useWorkspaceAccess';
import { useEnterApplication } from './useEnterApplication';
import PrintTemplates from '../billPrint/PrintTemplates';

interface Props {
  current?: WorkspaceApplication;
  group?: string;
  groupName?: string;
  selected?: WorkspaceResource;
  access: WorkspaceAccess;
  recentKey: readonly unknown[];
  disabled: boolean;
}
type EditMode = 'create' | 'settings';

function Settings({
  current,
  recentKey,
  mode,
  close,
}: Props & { mode: EditMode; close: () => void }) {
  const client = useQueryClient();
  const create = mode === 'create';
  const detail = useQuery({
    queryKey: appQueryKeys.detail(create ? undefined : current?.id),
    queryFn: () => appApi.detail(current!.id),
    enabled: !create && !!current,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(detail.data);
  const initialValues = useMemo(() => {
    if (!create) return snapshot.data && { ...snapshot.data };
    return {
      seq: 99,
      domain: current
        ? { id: current.domainId, name: current.domainName, number: current.domain }
        : null,
    };
  }, [create, current, snapshot.data]);
  const save = useCommandMutation({
    mutationFn: async (values: Record<string, unknown>) => {
      const payload = appValues(values);
      if (create) await appWorkspaceApi.createApp(payload);
      else await appApi.save({ ...payload, id: current!.id, version: snapshot.data!.version });
      return {
        key: (values.domain as { number: string }).number + '.' + payload.number,
        ...payload,
      };
    },
    successMessage: create ? '已创建应用，当前处于开发中' : '应用设置已保存',
    onSuccess: async (result) => {
      if (create) client.setQueryData(recentKey, result.key);
      else syncOpenedAppName(result.number, result.name);
      close();
      await refreshAppQueries(client, appSaveKeys);
    },
  });
  return (
    <ModalEditPage
      open
      title={create ? '新建应用' : '应用设置'}
      access={appAccess}
      width={760}
      onClose={close}
      loading={isInitialQueryPending(detail)}
      error={create ? null : getBlockingQueryError(detail)}
      onRetry={create ? undefined : () => void detail.refetch()}
      saving={save.isPending}
      onSave={async (values) => {
        await save.mutateAsync(values);
      }}
      maxColumns={2}
      fields={appFields(create, true)}
      snapshot={snapshot}
      initialValues={initialValues}
    />
  );
}

export default function WorkspaceApplicationActions(props: Props) {
  const { access, current, disabled } = props;
  const [mode, setMode] = useState<EditMode>();
  const [print, setPrint] = useState(false);
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const enter = useEnterApplication();
  const client = useQueryClient();
  const command = useCommandMutation({
    mutationFn: appWorkspaceApi.changeStatus,
    onSuccess: async (missingRole, form) => {
      if (missingRole) feedback.warning('应用已上线，当前页面入口尚未分配角色');
      else feedback.success(form.enabled ? '应用已上线' : '应用已下线');
      await refreshAppQueries(client, appEnabledKeys);
    },
  });
  function transition(app: WorkspaceApplication) {
    const action = app.enabled ? '下线' : '上线';
    void confirm({
      type: app.enabled ? 'destructive' : 'normal',
      title: action + '应用',
      description:
        '确认' +
        action +
        '“' +
        app.appName +
        '”？' +
        (app.enabled
          ? '所有用户将无法继续访问，业务数据、授权和历史版本均保留。'
          : '已发布资源和已应用的导航将按现有授权开放，未应用的编排草稿不会生效。'),
      confirmText: action,
      onConfirm: () =>
        command
          .mutateAsync({ id: app.id, version: app.version, enabled: !app.enabled })
          .then(() => undefined),
    });
  }
  const actions: PermissionAction[] = [];
  if (access.createApp) {
    actions.push({ key: 'create', label: '新建应用', disabled, onClick: () => setMode('create') });
  }
  if (current && access.createApp && access.savePlan) {
    actions.push({
      key: 'copy',
      label: '复制应用',
      disabled,
      onClick: () =>
        access.navigation.newPlan(current.domain + '.' + current.app, 'COPY', current.appName),
    });
  }
  if (current && access.create('SOLUTION')) {
    actions.push({
      key: 'compose',
      label: '制作方案',
      disabled,
      onClick: () => {
        const { group, groupName, selected } = props;
        const context: Record<string, string> = {
          application: current.domain + '.' + current.app,
          composeKinds: access.kinds.filter((kind) => kind !== 'SOLUTION').join(','),
        };
        // 预选范围不决定新方案所在的工作台分组，分组归属仍由方案保存权限单独控制。
        if (group && group !== ALL && groupName) {
          context.composeGroup = group;
          context.composeGroupName = groupName;
        }
        if (
          selected &&
          selected.application === context.application &&
          selected.kind !== 'SOLUTION' &&
          (selected.status === 'PUBLISHED' || selected.status === 'CHANGED')
        ) {
          context.composeKind = selected.kind;
          context.composeKey = selected.number;
          context.composeName = selected.name;
        }
        access.navigation.compose(context);
      },
    });
  }
  if (access.install) {
    actions.push({
      key: 'install',
      label: '安装方案',
      disabled,
      onClick: () => access.navigation.install(current && current.domain + '.' + current.app),
    });
  }
  if (current && access.reports.print && access.reports.catalog) {
    actions.push({
      key: 'printTemplates',
      label: '打印模板',
      disabled,
      onClick: () => setPrint(true),
    });
  }
  if (current && access.reports.home) {
    actions.push({
      key: 'home',
      label: '首页编排',
      disabled,
      onClick: () => access.navigation.home(current.domain + '.' + current.app),
    });
  }
  if (current && access.settings) {
    actions.push({
      key: 'settings',
      label: '应用设置',
      disabled,
      onClick: () => setMode('settings'),
    });
  }
  if (current?.enabled) {
    actions.push({ key: 'open', label: '打开应用', onClick: () => void enter(current.app) });
  }
  if (current?.managed && access.changeStatus(!current.enabled)) {
    actions.push({
      key: 'status',
      label: current.enabled ? '下线' : '上线',
      danger: current.enabled,
      disabled,
      loading: command.isPending,
      onClick: () => transition(current),
    });
  }
  return (
    <>
      <PermissionActions actions={actions} />
      {print && current && (
        <PrintTemplates
          application={current.domain + '.' + current.app}
          access={access.reports}
          onClose={() => setPrint(false)}
        />
      )}
      {mode && <Settings {...props} mode={mode} close={() => setMode(undefined)} />}
    </>
  );
}
