import type { BillDefinition } from '../billRuntime/types';
import { sameKind } from './designOptions';
import type { Change } from './model';
import type { Draft } from './types';

type Frame = Change & Pick<Draft, 'fills'>;
export interface Editor extends Change, Draft {
  baseline?: BillDefinition;
  baselineFills?: Draft['fills'];
  mergeKey?: string;
  past: Frame[];
  future: Frame[];
}

export function openDraft(draft: Draft): Editor {
  return {
    ...draft,
    baseline: draft.version == null ? undefined : draft.definition,
    baselineFills: draft.fills,
    selected: draft.definition.layout.id,
    past: [],
    future: [],
  };
}

function current(editor: Editor) {
  return { definition: editor.definition, selected: editor.selected, fills: editor.fills };
}
/** 回填绑定已发布实体中的字段。改名与扩容可沿用，切换类型、资料分类或引用目标后不能复用旧值。 */
export function retainedFills(draft: Draft, next: BillDefinition) {
  if (!draft.fills?.length) return draft.fills;
  const targets = new Set(draft.fills.map((fill) => fill.fieldId));
  const retained = new Set<string>();
  for (const entity of next.entities) {
    const before = draft.definition.entities.find((item) => item.id === entity.id);
    const base = draft.installed?.entities.find((item) => item.id === entity.id);
    if (!before || !base) continue;
    for (const field of entity.fields) {
      if (!targets.has(field.id)) continue;
      const previous = before.fields.find((item) => item.id === field.id);
      const original = base.fields.find((item) => item.id === field.id);
      if (
        previous &&
        sameKind(previous, field) &&
        (!original || (!original.required && field.required))
      )
        retained.add(field.id);
    }
  }
  return draft.fills.filter((fill) => retained.has(fill.fieldId));
}

export function edit(editor: Editor, next: Frame, mergeKey?: string): Editor {
  if (next.definition === editor.definition && !('fills' in next)) return editor;
  // 结构调整与回填声明一起撤销。删除新增字段或撤销保存必填时不能遗留孤立声明。
  if (editor.fills?.length && !('fills' in next)) {
    next = { ...next, fills: retainedFills(editor, next.definition) };
  }
  // 连续编辑同一属性只保留一次撤销，失焦、保存、切换选中项都会结束合并。
  if (mergeKey && editor.mergeKey === mergeKey) return { ...editor, ...next };
  return {
    ...editor,
    ...next,
    mergeKey,
    past: [...editor.past.slice(-49), current(editor)],
    future: [],
  };
}

export function step(editor: Editor, back: boolean): Editor {
  const next = back ? editor.past.at(-1) : editor.future[0];
  if (!next) return editor;
  return {
    ...editor,
    ...next,
    mergeKey: undefined,
    past: back ? editor.past.slice(0, -1) : [...editor.past, current(editor)],
    future: back ? [current(editor), ...editor.future] : editor.future.slice(1),
  };
}

export function savedEditor(editor: Editor, draft: Draft): Editor {
  // 保存只前移比较基线，撤销/重做历史属于设计会话。发布会更新字段锁，应清除旧历史。
  return {
    ...editor,
    ...draft,
    workspaceGroupId: undefined,
    workspaceGroupName: undefined,
    baseline: draft.definition,
    fills: draft.fills,
    baselineFills: draft.fills,
    mergeKey: undefined,
    ...((draft.publishedVersion ?? 0) !== (editor.publishedVersion ?? 0)
      ? { past: [], future: [] }
      : {}),
  };
}

export function dirty(editor: Editor) {
  return (
    !editor.baseline ||
    JSON.stringify(editor.definition) !== JSON.stringify(editor.baseline) ||
    JSON.stringify(editor.fills ?? []) !== JSON.stringify(editor.baselineFills ?? [])
  );
}
