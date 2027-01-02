import { useLayoutEffect, useRef, type ComponentRef, type ChangeEvent } from 'react';
import type { Input } from 'antd';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';

const maxLength = 1024;

/** 公式和取值规则共用文本编辑行为。未定位时从末尾追加，选择字段、函数后替换原选区。 */
export function useExpressionInsertion(value: string, onChange: (text: string) => void) {
  const feedback = useOperationFeedback();
  const ref = useRef<ComponentRef<typeof Input.TextArea>>(null);
  const located = useRef(false);
  const caret = useRef<number | null>(null);
  useLayoutEffect(() => {
    if (caret.current == null) return;
    // 等受控值写回后再恢复光标，否则浏览器会把光标移到表达式末尾。
    const input = ref.current?.nativeElement;
    if (input instanceof HTMLTextAreaElement) {
      input.focus();
      input.setSelectionRange(caret.current, caret.current);
    }
    caret.current = null;
  });
  function insert(text: string) {
    const input = ref.current?.nativeElement;
    if (!(input instanceof HTMLTextAreaElement)) return;
    const start = located.current ? input.selectionStart : value.length;
    const end = located.current ? input.selectionEnd : value.length;
    const next = value.slice(0, start) + text + value.slice(end);
    if (next.length > maxLength) {
      feedback.warning('插入后表达式将超过 ' + maxLength + ' 个字符');
      return;
    }
    if (next === value) {
      input.focus();
      input.setSelectionRange(end, end);
      return;
    }
    caret.current = start + text.length;
    onChange(next);
  }
  return {
    insert,
    editor: {
      ref,
      maxLength,
      value,
      onFocus: () => {
        located.current = true;
      },
      onChange: (event: ChangeEvent<HTMLTextAreaElement>) => onChange(event.target.value),
    },
  };
}
