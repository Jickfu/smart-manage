// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { EditorView } from '@codemirror/view';
import { expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import ScriptEditor from './ScriptEditor';

it('保存冻结和失败恢复不重建编辑器，保留脚本正文和选区', async () => {
  installJsdomBrowserStubs();
  vi.spyOn(EditorView.prototype, 'requestMeasure').mockImplementation(() => {});
  const container = document.createElement('div');
  const root = createRoot(container);
  const render = (value: string, disabled: boolean) =>
    act(async () => root.render(<ScriptEditor value={value} disabled={disabled} />));
  const getView = () => EditorView.findFromDOM(container.querySelector('.cm-content')!)!;
  try {
    await render('return 1', false);
    const editor = getView();
    editor.dispatch({
      changes: { from: 7, to: 8, insert: '2' },
      selection: { anchor: 7, head: 8 },
    });
    for (const disabled of [true, false]) {
      await render('return 2', disabled);
      expect(getView()).toBe(editor);
      expect(editor.state.readOnly).toBe(disabled);
      expect(editor.state.doc.toString()).toBe('return 2');
      expect(editor.state.selection.main.from).toBe(7);
      expect(editor.state.selection.main.to).toBe(8);
    }
  } finally {
    await act(async () => root.unmount());
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
});
