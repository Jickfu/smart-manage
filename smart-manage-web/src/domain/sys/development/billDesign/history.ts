import type { BillDefinition } from '../billRuntime/types';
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
export function edit(editor: Editor, next: Frame, mergeKey?: string): Editor {
  if (next.definition === editor.definition && !('fills' in next)) return editor;
  // 结构调整与回填声明一起撤销。删除新增字段或撤销保存必填时不能遗留孤立声明。
  if (editor.fills?.length && !('fills' in next)) {
    const existing = new Set(
      editor.installed?.entities.flatMap((section) => section.fields.map((field) => field.id)),
    );
    const targets = new Set(
      next.definition.entities.flatMap((section) =>
        section.fields
          .filter((field) => field.required || !existing.has(field.id))
          .map((field) => field.id),
      ),
    );
    next = { ...next, fills: editor.fills.filter((fill) => targets.has(fill.fieldId)) };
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
