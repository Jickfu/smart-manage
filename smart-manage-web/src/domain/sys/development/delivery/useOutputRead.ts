import { useEffect, useEffectEvent } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';

/** 文件由编辑器持有，表单、保存和撤销共用该状态。浏览器读文件和图片解码不可强制中断，取消或卸载后忽略旧结果。 */
export function useOutputRead(
  file: File | undefined,
  read: (file: File) => Promise<string>,
  finish: (value: string) => void,
  release: () => void,
  warning: string,
) {
  const feedback = useOperationFeedback();
  const complete = useEffectEvent((value?: string) => {
    try {
      if (value === undefined) throw new Error();
      finish(value);
    } catch {
      feedback.warning(warning);
    } finally {
      release();
    }
  });
  useEffect(() => {
    if (!file) return;
    let cancelled = false;
    void read(file).then(
      (value) => {
        if (!cancelled) complete(value);
      },
      () => {
        if (!cancelled) complete();
      },
    );
    return () => {
      cancelled = true;
    };
  }, [file, read]);
}
