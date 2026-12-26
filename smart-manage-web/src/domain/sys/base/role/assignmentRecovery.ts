import { ApiError } from '@/api/ApiError';
import type { ConfirmOperation } from '@/domain/common/component/operationConfirmTypes';

export const isAssignmentConflict = (error: unknown) =>
  error instanceof ApiError && error.apiCode === 100409;

/** 冲突后退出失效的确认弹框，由分配页保留草稿并提示核对。 */
export async function submitRoleAssignment(save: () => Promise<unknown>) {
  try {
    await save();
  } catch (error) {
    if (!isAssignmentConflict(error)) throw error;
  }
}

export function confirmRoleRefresh(
  confirm: ConfirmOperation,
  dirty: boolean,
  refresh: () => Promise<void>,
) {
  if (!dirty) return void refresh();
  void confirm({
    type: 'warning',
    title: '刷新核对角色分配',
    description: '刷新成功后将放弃未保存的修改，重新读取角色与当前分配结果。是否继续？',
    confirmText: '放弃修改并刷新',
    cancelText: '保留修改',
    onConfirm: refresh,
  });
}
