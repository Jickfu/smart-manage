import type { BillControl, BillDefinition } from '../billRuntime/types';
import { designIndex, fitsLayout, place, type Change, type DesignIndex } from './model';

export type Arrangement = 'Card' | 'Flex' | 'FieldPanel' | 'move';
export interface LayoutRequest {
  kind: Arrangement;
  ids: string[];
  title?: string;
  target?: string;
  direction?: 'row' | 'column';
}

export function canArrange(index: DesignIndex, selected: string) {
  const parent = index.parents.get(selected);
  if (!parent || parent.type === 'EntryTable' || index.controls.get(selected)?.type === 'Card')
    return false;
  if (parent.type !== 'FieldPanel' || (parent.children?.length ?? 0) > 1) return true;
  // 仅有一个字段时不能再拆分，只有其他单头面板可接收时才开放移动。
  return Array.from(index.controls.values()).some(
    (node) => node !== parent && node.type === 'FieldPanel',
  );
}

/** 可移动范围只含同一个容器下的兄弟控件。分录列不能换实体，卡片始终留在根层。 */
export function arrangementScope(index: DesignIndex, selected: string) {
  const parent = index.parents.get(selected);
  if (!parent || !canArrange(index, selected)) return;
  const fields = parent.type === 'FieldPanel';
  const siblings = (parent.children ?? []).filter((item) => item.type !== 'Card');
  const kinds: Arrangement[] = fields ? (siblings.length > 1 ? ['FieldPanel'] : []) : ['Flex'];
  if (!fields && !index.parents.has(parent.id)) kinds.push('Card');
  return { parent, siblings, kinds };
}

/** 用大纲的实际顺序和路径区分同名容器，排除选中子树，避免把容器移入自己。 */
export function layoutTargets(
  root: BillControl,
  index: DesignIndex,
  parent: BillControl,
  ids: string[],
) {
  const excluded = new Set(ids);
  const targets: { value: string; label: string }[] = [];
  function visit(node: BillControl, label: string) {
    if (excluded.has(node.id)) return;
    const host =
      parent.type === 'FieldPanel'
        ? node.type === 'FieldPanel'
        : node.type === 'Flex' || node.type === 'Card';
    if (host && node !== parent) targets.push({ value: node.id, label });
    if (node.type === 'Flex' || node.type === 'Card') {
      node.children?.forEach((child, offset) =>
        visit(child, label + ' / ' + (offset + 1) + '. ' + index.caption(child)),
      );
    }
  }
  visit(root, index.caption(root));
  return targets;
}

export function arrangeLayout(
  definition: BillDefinition,
  selected: string,
  request: LayoutRequest,
): Change | string {
  const index = designIndex(definition);
  const scope = arrangementScope(index, selected);
  if (!scope) return '请选择字段面板中的字段或可移动的容器';
  const { parent, siblings, kinds } = scope;
  const { kind, ids } = request;
  // 以大纲顺序组合，勾选先后不能改变原有的阅读顺序。
  const chosen = new Set(ids);
  const items = siblings.filter((item) => chosen.has(item.id));
  if (!items.length || items.length !== ids.length) return '请选择同一容器中的控件';
  let result: Change;
  if (kind === 'move') {
    if (
      !layoutTargets(definition.layout, index, parent, ids).some(
        (target) => target.value === request.target,
      )
    )
      return '请选择可放置的目标容器';
    result = { definition: structuredClone(definition), selected: request.target! };
  } else {
    if (!kinds.includes(kind)) return '当前控件不支持该布局';
    const split = kind === 'FieldPanel';
    if (split && items.length === siblings.length) return '请在原字段布局面板中至少保留一个字段';
    // 新容器与工具箱使用同一条新增命令。字段分组紧跟原面板，其他容器占据首个选中项的位置。
    const created = place(
      definition,
      { kind: 'create', tool: kind },
      split ? parent.id : items[0]!.id,
      split ? 'after' : 'before',
    );
    if (typeof created === 'string') return created;
    result = created;
  }
  const next = designIndex(result.definition);
  const source = next.controls.get(parent.id)!;
  const destination = next.controls.get(result.selected)!;
  const moving = source.children!.filter((item) => chosen.has(item.id));
  if (moving.some((item) => !fitsLayout(next, destination, item))) return '控件嵌套最多 12 层';
  source.children = source.children!.filter((item) => !chosen.has(item.id));
  (destination.children ??= []).push(...moving);
  if (kind === 'move') result.selected = moving[0]!.id;
  else {
    if (request.title?.trim()) destination.title = request.title.trim();
    if (kind === 'FieldPanel') destination.maxColumns = parent.maxColumns ?? 4;
    else destination.direction = request.direction ?? (kind === 'Flex' ? 'row' : 'column');
  }
  return result;
}

export function unwrapLayout(definition: BillDefinition, id: string): Change | undefined {
  const next = structuredClone(definition);
  const index = designIndex(next);
  const node = index.controls.get(id);
  const parent = index.parents.get(id);
  if (!node || !parent || (node.type !== 'Flex' && node.type !== 'Card') || !node.children?.length)
    return;
  parent.children!.splice(parent.children!.indexOf(node), 1, ...node.children);
  return { definition: next, selected: node.children[0]!.id };
}
