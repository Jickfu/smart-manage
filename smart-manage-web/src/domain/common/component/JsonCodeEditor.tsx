import { useEffect, useRef, useState } from 'react';
import { javascript } from '@codemirror/lang-javascript';
import { Compartment, EditorState, Transaction } from '@codemirror/state';
import { EditorView } from '@codemirror/view';
import { basicSetup } from 'codemirror';
import './JsonCodeEditor.css';

export interface JsonCodeEditorProps {
  value?: string;
  onChange?: (value: string) => void;
  readOnly?: boolean;
  ariaLabel?: string;
}

/** 通用 JSON 编辑器；兼容 Ant Design Form 的 value/onChange 受控组件协议。 */
export default function JsonCodeEditor({
  value = '',
  onChange,
  readOnly = false,
  ariaLabel = 'JSON 编辑器',
}: JsonCodeEditorProps) {
  const hostRef = useRef<HTMLDivElement>(null);
  const editorRef = useRef<EditorView | null>(null);
  const [configuration] = useState(() => new Compartment());
  const initialValueRef = useRef(value);
  const onChangeRef = useRef(onChange);

  useEffect(() => {
    onChangeRef.current = onChange;
  }, [onChange]);

  useEffect(() => {
    if (!hostRef.current) return;
    const state = EditorState.create({
      doc: initialValueRef.current,
      extensions: [
        basicSetup,
        javascript(),
        configuration.of([]),
        EditorView.lineWrapping,
        // 编辑器在外层容器绘制聚焦外框，需通过公开主题单独关闭。
        EditorView.theme({ '&.cm-focused': { outline: 'none' } }),
        EditorView.updateListener.of((update) => {
          // 表单回填只同步编辑器，不能反向触发用户输入和草稿保护。
          if (
            update.transactions.some(
              (change) => change.docChanged && !change.annotation(Transaction.remote),
            )
          ) {
            onChangeRef.current?.(update.state.doc.toString());
          }
        }),
      ],
    });
    const editor = new EditorView({ state, parent: hostRef.current });
    editorRef.current = editor;
    return () => {
      editorRef.current = null;
      editor.destroy();
    };
  }, [configuration]);

  useEffect(() => {
    // 命令执行期间只切换编辑权限，保持文档、选区与撤销历史。
    editorRef.current?.dispatch({
      effects: configuration.reconfigure([
        EditorState.readOnly.of(readOnly),
        EditorView.editable.of(!readOnly),
        EditorView.contentAttributes.of({ 'aria-label': ariaLabel }),
      ]),
    });
  }, [ariaLabel, configuration, readOnly]);

  useEffect(() => {
    const editor = editorRef.current;
    if (!editor || editor.state.doc.toString() === value) return;
    editor.dispatch({
      changes: { from: 0, to: editor.state.doc.length, insert: value },
      annotations: [Transaction.remote.of(true), Transaction.addToHistory.of(false)],
    });
  }, [value]);

  return <div ref={hostRef} className="sm-json-code-editor" />;
}
