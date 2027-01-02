import type { Ref } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { designFileLimit } from './designFile';

/** 单条设计文件共用选择和体积限制。保留原始文本，由各自的解析器验证内容。 */
export function DesignFileInput({
  ref,
  label,
  disabled,
  onSelect,
}: {
  ref: Ref<HTMLInputElement>;
  label: string;
  disabled?: boolean;
  onSelect: (file: File) => void;
}) {
  const feedback = useOperationFeedback();
  return (
    <input
      hidden
      ref={ref}
      type="file"
      accept=".json,application/json"
      aria-label={label}
      disabled={disabled}
      onChange={(event) => {
        const file = event.target.files?.[0];
        event.target.value = '';
        if (!file) return;
        if (file.size > designFileLimit) {
          feedback.warning(label + '不能超过 2 MB');
          return;
        }
        onSelect(file);
      }}
    />
  );
}
