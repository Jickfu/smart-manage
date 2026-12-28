import type { FlowInstance, FlowLog, TaskStatus } from './types';

export const documentNumberLabel = (number: string, currentNumber?: string | null) =>
  currentNumber && currentNumber !== number ? `${number}（现为 ${currentNumber}）` : number;

export const phaseLabels = {
  RUNNING: '运行中',
  SUSPENDED: '已挂起',
  ENDED: '已结束',
  APPROVED: '已通过',
  REJECTED: '已驳回',
  WITHDRAWN: '已撤回',
  TERMINATED: '已终止',
};

export const taskLabels: Record<TaskStatus, string> = {
  TODO: '待处理',
  DONE: '已处理',
  CANCELLED: '已失效',
};

export const instanceLabel = (instance: FlowInstance) =>
  phaseLabels[instance.outcome ?? instance.status] ?? instance.status;

// 历史执行记录保持原文，只在展示时统一业务服务的名称。
export const actionLabel = (log: Pick<FlowLog, 'action'>) => {
  if (log.action === '业务动作成功') return '业务服务调用成功';
  return Object.hasOwn(phaseLabels, log.action)
    ? phaseLabels[log.action as keyof typeof phaseLabels]
    : log.action;
};
