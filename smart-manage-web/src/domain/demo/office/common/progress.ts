export interface WorkflowProgress {
  round: number;
  state: string;
  currentNode?: string;
}

export const workflowStates: Record<string, string> = {
  RUNNING: '运行中',
  SUSPENDED: '挂起',
  APPROVED: '通过',
  REJECTED: '驳回',
  WITHDRAWN: '撤回',
  TERMINATED: '终止',
};

export function progressLabel(progress?: WorkflowProgress) {
  if (!progress) return '—';
  const state = workflowStates[progress.state] ?? progress.state;
  const node = ['RUNNING', 'SUSPENDED'].includes(progress.state) ? progress.currentNode : undefined;
  return ['第 ' + progress.round + ' 轮', state, node].filter(Boolean).join(' · ');
}
