import type { BillDefinition } from '../billRuntime/types';
import type { Change } from './model';
import type { Draft } from './types';

export interface Editor extends Change {
  version?: number;
  publishedVersion?: number;
  baseline?: BillDefinition;
  installed?: BillDefinition | null;
  mergeKey?: string;
  past: Change[];
  future: Change[];
}

export function openDraft(draft: Draft): Editor {
  return {
    ...draft,
    baseline: draft.version == null ? undefined : draft.definition,
    selected: draft.definition.layout.id,
    past: [],
    future: [],
  };
}

function current(editor: Editor) {
  return { definition: editor.definition, selected: editor.selected };
}
export function edit(editor: Editor, next: Change, mergeKey?: string): Editor {
  if (next.definition === editor.definition) return editor;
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
    baseline: draft.definition,
    mergeKey: undefined,
    ...((draft.publishedVersion ?? 0) !== (editor.publishedVersion ?? 0)
      ? { past: [], future: [] }
      : {}),
  };
}

export function dirty(editor: Editor) {
  return !editor.baseline || JSON.stringify(editor.definition) !== JSON.stringify(editor.baseline);
}
