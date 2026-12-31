import { useEffect, useEffectEvent, useRef } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PageComponentProps } from '@/domain/common/page/types';

/** 只消费显式定位。已打开的设计页保留自己的草稿和撤销历史，普通激活不重新选中节点。 */
export function useWorkspaceBinding(
  { active, billId, context }: PageComponentProps,
  ready: boolean,
  select: (binding: string) => boolean,
) {
  const feedback = useOperationFeedback();
  const handled = useRef<string | undefined>(undefined);
  const locate = useEffectEvent((binding: string) => {
    if (!select(binding)) feedback.warning('当前设计中已没有该绑定，请核对草稿与发布版本');
  });
  const revision = context?.revision;
  const binding = context?.bindingId;
  useEffect(() => {
    if (!active || !billId || !ready || !binding || !revision || revision === handled.current)
      return;
    handled.current = revision;
    locate(binding);
  }, [active, billId, ready, binding, revision]);
}
