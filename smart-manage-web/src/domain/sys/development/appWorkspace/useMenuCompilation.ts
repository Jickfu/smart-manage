import { useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { menuMutationKeys } from '../../base/menu/menuMutationKeys';
import { refreshAppQueries } from '../../base/app/appMutationKeys';
import { appWorkspaceApi } from './api';
import {
  menuImpact,
  visibleMenus,
  type MenuCompilation,
  type MenuDraftCommand,
  type MenuItem,
  type SaveMenuDraft,
} from './menuCompilation';
import type { WorkspaceApplication } from './types';
import type { WorkspaceAccess } from './useWorkspaceAccess';
import type { MenuEditor } from './WorkspaceMenuDialog';

export interface LocalMenuDraft {
  application: string;
  data: MenuCompilation;
  items: MenuItem[];
}

export interface WorkspaceMenuProps {
  scope: readonly unknown[];
  active: boolean;
  application: string;
  current: WorkspaceApplication;
  access: WorkspaceAccess;
  draft?: LocalMenuDraft;
  onDraft: (draft?: LocalMenuDraft) => void;
  onPending: (pending: boolean) => void;
}

export const allMenus = '@all';

type MenuCommand =
  | { action: 'save'; form: SaveMenuDraft }
  | { action: 'apply' | 'discard'; form: MenuDraftCommand }
  | { action: 'refresh' };

export function useMenuCompilation({
  data,
  application,
  current,
  access,
  draft,
  onDraft,
  onPending,
  capture,
  release,
  reload,
}: WorkspaceMenuProps & {
  data: MenuCompilation;
  capture: () => void;
  release: () => void;
  reload: () => Promise<void>;
}) {
  const local = draft?.items;
  const [editor, setEditor] = useState<MenuEditor>();
  const [selected, setSelected] = useState(allMenus);
  const [mode, setMode] = useState('draft');
  const confirm = useOperationConfirm();
  const client = useQueryClient();
  const items = local ?? (data.id ? data.draft : data.live);
  const shown = mode === 'live' ? data.live : items;
  const selection = shown.find((row) => row.menu.number === selected);
  const parent = selection?.menu.level === 0 ? selected : selection?.parentNumber;
  const command = useCommandMutation({
    mutationFn: async (request: MenuCommand) => {
      if (request.action === 'save') await appWorkspaceApi.saveMenus(request.form);
      else if (request.action === 'apply') await appWorkspaceApi.applyMenus(request.form);
      else if (request.action === 'discard') await appWorkspaceApi.discardMenus(request.form);
    },
    onMutate: () => onPending(true),
    onSettled: () => onPending(false),
    successMessage: ({ action }) =>
      ({ save: '编排草稿已保存', apply: '导航已更新', discard: '草稿已放弃', refresh: '已刷新' })[
        action
      ],
    onSuccess: async (_, { action }) => {
      await Promise.all([
        reload(),
        action === 'apply'
          ? refreshAppQueries(client, menuMutationKeys(data.live.map((row) => row.menu.id!)))
          : undefined,
      ]);
      onDraft();
      setMode('draft');
    },
  });
  const busy = command.isPending;
  const editable = mode === 'draft' && !data.stale && !busy && access.saveMenus;
  function update(next: MenuItem[]) {
    if (mode === 'live' || busy || data.stale || !access.saveMenus || next === items) return;
    if (!next.length && !data.id) {
      onDraft();
      release();
      return;
    }
    onDraft({ application, data, items: next });
  }
  function edit(value: MenuEditor) {
    capture();
    setEditor(value);
  }
  function reset() {
    if (!local) {
      command.mutate({ action: 'refresh' });
      return;
    }
    void confirm({
      type: 'warning',
      title: '放弃未保存的修改？',
      description: '重新加载“' + current.appName + '”的编排草稿，丢弃未保存的修改。',
      onConfirm: () => command.mutateAsync({ action: 'refresh' }),
    });
  }
  function finish(apply: boolean) {
    if (!data.id || data.version === undefined) return;
    // 确认期间查询可能换版。提交用户看到的草稿标识和版本，由服务端拒绝过期确认。
    const form = { application, id: data.id, version: data.version };
    const impact = menuImpact(data.live, items, data.quickLaunchCounts);
    const unassigned = visibleMenus(items).filter(
      (row) => permissions.get(row.menu.permissionId ?? '')?.assigned === false,
    );
    const roleWarning = unassigned.length
      ? '有 ' + unassigned.length + ' 个入口权限尚未分配角色。'
      : '';
    void confirm({
      type: apply ? 'warning' : 'destructive',
      title: apply ? '应用菜单编排' : '放弃编排草稿',
      description: apply
        ? '“' +
          current.appName +
          '”新增 ' +
          impact.created +
          ' 项，修改 ' +
          impact.modified +
          ' 项，其中移动 ' +
          impact.moved +
          ' 项，隐藏 ' +
          impact.hidden +
          ' 个页面，可能影响 ' +
          impact.links +
          ' 条快速发起配置。' +
          roleWarning +
          '不会变更角色授权。'
        : '确认放弃“' + current.appName + '”的菜单草稿？已应用菜单保持不变。',
      onConfirm: () => command.mutateAsync({ action: apply ? 'apply' : 'discard', form }),
    });
  }
  const permissions = new Map(data.permissions.map((row) => [row.id, row]));
  return {
    local,
    items,
    editor,
    setEditor,
    mode,
    setMode,
    selected,
    setSelected,
    shown,
    selection,
    parent,
    permissions,
    busy,
    editable,
    edit,
    update,
    reset,
    finish,
    save: () =>
      command.mutate({
        action: 'save',
        form: { application, baseline: data.baseline, id: data.id, version: data.version, items },
      }),
  };
}
