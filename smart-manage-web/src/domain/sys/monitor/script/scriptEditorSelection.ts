import type { EditorState } from '@codemirror/state';

/** 有选区时执行选区，否则执行完整文档。 */
export function getExecutableScriptFromState(state: EditorState): string {
  const selection = state.selection.main;
  // 纯空白也属于明确选区，不能因为 trim 后为空就扩大到全文。
  return selection.empty
    ? state.doc.toString().trim()
    : state.sliceDoc(selection.from, selection.to).trim();
}
