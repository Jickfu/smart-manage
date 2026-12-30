import { createContext, useContext } from 'react';
import type { Review, Settings } from './types';

export const reviewView = 'workflow.solutionReview';
export interface ReviewEditor {
  review: Review;
  settings: Settings;
  disabled: boolean;
  flowStale: boolean;
  change: (patch: Partial<Settings>) => void;
}

// 工作流扩展读取宿主本次打开的草稿，禁止把包正文、表单值或操作回调写入全局注册表。
export const ReviewContext = createContext<ReviewEditor | null>(null);

export function useReviewEditor() {
  const state = useContext(ReviewContext);
  if (!state) throw new Error('缺少方案审核上下文');
  return state;
}
