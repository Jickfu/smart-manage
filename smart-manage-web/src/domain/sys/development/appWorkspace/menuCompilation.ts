import type { MenuFeatureVO, MenuReferenceVO, MenuSaveForm } from '../../base/menu/types';

export interface MenuItem {
  menu: MenuSaveForm & { number: string };
  parentNumber?: string | null;
  enabled: boolean;
}

export interface MenuCompilation {
  baseline: string;
  id?: string;
  version?: number;
  stale: boolean;
  live: MenuItem[];
  draft: MenuItem[];
  features: (MenuFeatureVO & { visible?: boolean })[];
  permissions: (MenuReferenceVO & { assigned?: boolean; appLevel?: boolean })[];
  installedMenuIds: string[];
  quickLaunchCounts: Record<string, number>;
}
export interface MenuDraftCommand {
  application: string;
  id: string;
  version: number;
}
export type SaveMenuDraft = Partial<MenuDraftCommand> & {
  application: string;
  baseline: string;
  items: MenuItem[];
};

export function peers(items: MenuItem[], parent?: string | null) {
  return (
    items
      .filter((row) => (row.parentNumber ?? null) === (parent ?? null))
      // 运行侧先读取分组再读取页面，同序号时分组优先。
      .sort(
        (left, right) =>
          (left.menu.sort ?? 99) - (right.menu.sort ?? 99) || left.menu.level - right.menu.level,
      )
  );
}

export function visibleMenus(items: MenuItem[]) {
  const groups = new Set(
    items.filter((row) => row.enabled && row.menu.level === 0).map((row) => row.menu.number),
  );
  const pages = items.filter(
    (row) =>
      row.enabled && row.menu.level === 1 && (!row.parentNumber || groups.has(row.parentNumber)),
  );
  const used = new Set(pages.map((row) => row.parentNumber));
  return items.filter((row) =>
    row.menu.level === 0 ? used.has(row.menu.number) : pages.includes(row),
  );
}

/** 只重排目标同级，父级与子页不混排。按钮和拖动都以目标兄弟为锚点。 */
export function moveMenu(
  items: MenuItem[],
  number: string,
  parent: string | null,
  anchor?: string,
  after = false,
) {
  const source = items.find((row) => row.menu.number === number);
  if (
    !source ||
    number === anchor ||
    (parent &&
      (source.menu.level === 0 ||
        !items.some((row) => row.menu.level === 0 && row.menu.number === parent)))
  )
    return items;
  const target = peers(
    items.filter((row) => row !== source),
    parent,
  );
  const pos = anchor ? target.findIndex((row) => row.menu.number === anchor) : target.length;
  if (pos < 0) return items;
  target.splice(pos + (anchor && after ? 1 : 0), 0, { ...source, parentNumber: parent });
  const sorted = new Map(
    target.map((row, index) => [
      row.menu.number,
      { ...row, menu: { ...row.menu, sort: (index + 1) * 10 } },
    ]),
  );
  return items.map((row) => sorted.get(row.menu.number) ?? row);
}

function targetChanged(before: MenuSaveForm, after: MenuSaveForm) {
  const fields = [
    'featureId',
    'targetType',
    'component',
    'path',
    'externalUrl',
    'externalOpenMode',
  ] as const;
  return fields.some((key) => (before[key] ?? null) !== (after[key] ?? null));
}

/** 用应用内稳定编码对照，忽略草稿里尚未落库的分组 ID、菜单 ID 和版本。 */
export function menuDifferences(before: MenuItem[], after: MenuItem[]) {
  const original = new Map(before.map((row) => [row.menu.number, row]));
  const changes: { number: string; name: string; summary: string }[] = [];
  for (const { menu, parentNumber, enabled } of after) {
    const previous = original.get(menu.number);
    const summary: string[] = [];
    if (!previous) summary.push('新增');
    else {
      const old = previous.menu;
      if (menu.name !== old.name) summary.push('原名称为“' + old.name + '”');
      if ((previous.parentNumber ?? null) !== (parentNumber ?? null))
        summary.push((previous.parentNumber ?? '根级') + ' → ' + (parentNumber ?? '根级'));
      if (previous.enabled !== enabled) summary.push(enabled ? '启用' : '停用');
      if (menu.sort !== old.sort) summary.push('调整排序');
      if (menu.permissionId !== old.permissionId) summary.push('变更权限');
      if (targetChanged(old, menu)) summary.push('变更目标');
      if ((menu.icon ?? '') !== (old.icon ?? '')) summary.push('修改图标');
      if ((menu.description ?? '') !== (old.description ?? '')) summary.push('修改描述');
    }
    if (summary.length)
      changes.push({ number: menu.number, name: menu.name, summary: summary.join('，') });
    original.delete(menu.number);
  }
  // 只会出现在过期草稿中，旧草稿不能直接应用覆盖后来新增的菜单。
  for (const { menu } of original.values()) {
    changes.push({ number: menu.number, name: menu.name, summary: '仅在已应用菜单中' });
  }
  return changes;
}

/** 父级启停和位置变化也会影响下级页面，快速发起按页面只计一次。 */
export function menuImpact(before: MenuItem[], after: MenuItem[], usage: Record<string, number>) {
  const visible = new Map(visibleMenus(after).map((row) => [row.menu.number, row]));
  const pages = visibleMenus(before).filter((row) => row.menu.level === 1);
  const previously = new Map(before.map((row) => [row.menu.number, row]));
  const affected = pages.filter((page) => {
    const next = visible.get(page.menu.number);
    if (
      !next ||
      targetChanged(page.menu, next.menu) ||
      page.menu.permissionId !== next.menu.permissionId
    )
      return true;
    const oldPermission = previously.get(page.parentNumber ?? '')?.menu.permissionId;
    const newPermission = visible.get(next.parentNumber ?? '')?.menu.permissionId;
    return oldPermission !== newPermission;
  });
  const moved = after.filter(
    (row) =>
      previously.has(row.menu.number) &&
      (previously.get(row.menu.number)?.parentNumber ?? null) !== (row.parentNumber ?? null),
  );
  return {
    hidden: pages.filter((row) => !visible.has(row.menu.number)).length,
    moved: moved.length,
    created: after.filter((row) => !previously.has(row.menu.number)).length,
    modified: menuDifferences(before, after).filter((row) => previously.has(row.number)).length,
    links: affected.reduce((count, row) => count + (usage[row.menu.id!] ?? 0), 0),
  };
}
