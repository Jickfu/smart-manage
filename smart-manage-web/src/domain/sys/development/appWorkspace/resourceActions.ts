import type { PermissionAction } from '@/domain/common/page/access/access';
import { appWorkspaceAccess } from './permissions';
import type { WorkspaceResource } from './types';
import type { WorkspaceAccess } from './useWorkspaceAccess';
import type { WorkspaceBrowser } from './useWorkspaceBrowser';

/** 工具栏只组合工作台命令与原编辑器入口，发布、安装和流程换绑保留在各自工具中。 */
export function resourceActions(
  browser: WorkspaceBrowser,
  access: WorkspaceAccess,
  move: (resource: WorkspaceResource) => void,
  relations: (resource: WorkspaceResource) => void,
  fieldAccess: (resource: WorkspaceResource) => void,
) {
  const { kind, application, selected } = browser;
  const { navigation } = access;
  // 首次保存时的自动归组也需要移动权限，无权时只传所属应用和源单。
  const group = (id?: string) =>
    id && access.move
      ? { id, name: browser.groups.find((item) => item.id === id)?.name }
      : undefined;
  const actions: PermissionAction[] = [];
  if (access.create(kind)) {
    actions.push({
      key: 'create',
      label: kind === 'BILL' ? '新增单据' : '新增',
      disabled: !!browser.deleted || browser.loading,
      onClick: () => navigation.create(kind, application, group(browser.groupId)),
    });
    if (kind === 'BILL') {
      actions.push({
        key: 'createMaster',
        label: '新增基础资料',
        disabled: !!browser.deleted || browser.loading,
        onClick: () =>
          navigation.create(kind, application, group(browser.groupId), {
            objectKind: 'MASTER_DATA',
          }),
      });
    }
  }
  if (
    selected?.kind === 'BILL' &&
    selected.objectKind !== 'MASTER_DATA' &&
    selected.publishedVersion &&
    access.create('RULE')
  ) {
    actions.push({
      key: 'newRule',
      label: '新建转换规则',
      onClick: () =>
        navigation.create('RULE', application, group(selected.groupId), {
          sourceKey: selected.number,
        }),
    });
  }
  if (
    selected?.kind === 'BILL' &&
    selected.status !== 'CODE' &&
    selected.objectKind !== 'MASTER_DATA' &&
    selected.publishedVersion &&
    access.create('REPORT')
  ) {
    actions.push({
      key: 'report',
      label: '新建报表',
      onClick: () =>
        navigation.create('REPORT', application, group(selected.groupId), {
          sourceKey: selected.number,
        }),
    });
  }
  if (access.move) {
    actions.push({
      key: 'move',
      label: '移动分组',
      permission: appWorkspaceAccess.permissions.move,
      disabled: !selected,
      onClick: () => selected && move(selected),
    });
  }
  if (access.relations) {
    actions.push({
      key: 'relations',
      label: '关联',
      permission: appWorkspaceAccess.permissions.relations,
      disabled: !selected || !access.inspect(selected),
      onClick: () => selected && access.inspect(selected) && relations(selected),
    });
  }
  if (kind === 'SOLUTION' && navigation.available('SOLUTION')) {
    actions.push({
      key: 'solutions',
      label: '方案管理',
      onClick: () => navigation.solutions(application),
    });
  }
  if (kind === 'FLOW' && navigation.flowAccess.management) {
    actions.push({
      key: 'management',
      label: '适用方案',
      disabled: !selected,
      onClick: () => selected && navigation.open(selected, 'management'),
    });
  }
  if (selected?.kind === 'BILL' && selected.status !== 'CODE' && access.detail(selected)) {
    if (selected.publishedVersion && access.fieldAccess) {
      actions.push({
        key: 'fieldAccess',
        label: '字段权限',
        onClick: () => fieldAccess(selected),
      });
    }
    const views = { entity: '字段与实体', form: '表单布局', list: '列表布局' } as const;
    for (const view of Object.keys(views) as (keyof typeof views)[]) {
      actions.push({
        key: view,
        label: views[view],
        onClick: () => navigation.open(selected, view),
      });
    }
  }
  return actions;
}
