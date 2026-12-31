import type { BillRecord, BillRowAction } from './types';

// 未启用角色范围的单据沿用原有权限。明确返回空数组时，即便有功能权限也只能查看。
export function allowsRowAction(row: BillRecord | undefined, action: BillRowAction) {
  return !!row && (row.rowActions == null || row.rowActions.includes(action));
}
