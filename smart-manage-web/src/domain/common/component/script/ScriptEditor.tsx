import { forwardRef, useEffect, useImperativeHandle, useRef } from 'react';
import { javascript } from '@codemirror/lang-javascript';
import { Compartment, EditorState } from '@codemirror/state';
import { EditorView, keymap } from '@codemirror/view';
import { basicSetup } from 'codemirror';
import { getExecutableScriptFromState } from './scriptEditorSelection';

import './scriptEditor.css';

const editingMode = new Compartment();
const editingExtensions = (disabled: boolean) => [
  EditorView.editable.of(!disabled),
  EditorState.readOnly.of(disabled),
];

interface ScriptEditorProps {
  value?: string;
  onChange?: (value: string) => void;
  onExecute?: (script: string) => void;
  disabled?: boolean;
  className?: string;
}

export interface ScriptEditorRef {
  getExecutableScript: () => string;
}

const ScriptEditor = forwardRef<ScriptEditorRef, ScriptEditorProps>(function ScriptEditor(
  { value = '', onChange, onExecute, disabled = false, className },
  ref,
) {
  const hostRef = useRef<HTMLDivElement>(null);
  const editorRef = useRef<EditorView | null>(null);
  const initialRef = useRef({ value, disabled });
  const changeRef = useRef(onChange);
  const executeRef = useRef(onExecute);

  useImperativeHandle(ref, () => ({
    getExecutableScript: () =>
      editorRef.current ? getExecutableScriptFromState(editorRef.current.state) : '',
  }));

  useEffect(() => {
    changeRef.current = onChange;
    executeRef.current = onExecute;
  }, [onChange, onExecute]);

  useEffect(() => {
    const editor = editorRef.current;
    if (!editor || editor.state.doc.toString() === value) return;
    editor.dispatch({ changes: { from: 0, to: editor.state.doc.length, insert: value } });
  }, [value]);

  useEffect(() => {
    if (!hostRef.current) return;
    const state = EditorState.create({
      doc: initialRef.current.value,
      extensions: [
        basicSetup,
        javascript(),
        EditorView.lineWrapping,
        editingMode.of(editingExtensions(initialRef.current.disabled)),
        // 编辑器在外层容器绘制聚焦外框，需通过公开主题单独关闭。
        EditorView.theme({
          '&': { height: '100%' },
          '&.cm-focused': { outline: 'none' },
          '.cm-scroller': { overflow: 'auto' },
        }),
        EditorView.updateListener.of((update) => {
          if (update.docChanged) changeRef.current?.(update.state.doc.toString());
        }),
        keymap.of([
          {
            key: 'Ctrl-e',
            run: (view) => {
              if (!executeRef.current) return false;
              executeRef.current(getExecutableScriptFromState(view.state));
              return true;
            },
          },
        ]),
      ],
    });
    const editor = new EditorView({ state, parent: hostRef.current });
    editorRef.current = editor;
    return () => {
      editorRef.current = null;
      editor.destroy();
    };
  }, []);

  useEffect(() => {
    // 保存期间仅切换只读配置，保留当前正文、选区和撤销历史。
    const editor = editorRef.current;
    if (!editor || editor.state.readOnly === disabled) return;
    editor.dispatch({ effects: editingMode.reconfigure(editingExtensions(disabled)) });
  }, [disabled]);

  return (
    <div ref={hostRef} className={['sm-script-editor', className].filter(Boolean).join(' ')} />
  );
});

export default ScriptEditor;
