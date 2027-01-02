import { useRef } from 'react';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkspaceLocation } from './useWorkspaceLocation';

/** 只消费显式定位。已打开的设计页保留自己的草稿和撤销历史，普通激活不重新选中节点。 */
export function useWorkspaceBinding(
  { active, billId, context }: PageComponentProps,
  ready: boolean,
  select: (binding: string) => boolean,
) {
  const feedback = useOperationFeedback();
  const handledRef = useRef<string | undefined>(undefined);
  const revision = active && billId && ready ? context?.revision : undefined;
  useWorkspaceLocation({ handledRef, revision, target: context?.bindingId }, (binding) => {
    if (!select(binding)) feedback.warning('当前设计中已没有该绑定，请核对草稿与发布版本');
  });
}
