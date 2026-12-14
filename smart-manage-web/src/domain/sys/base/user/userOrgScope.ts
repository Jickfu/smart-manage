export const UNASSIGNED_KEY = '__unassigned__';

/** 未分配是无任何任职的独立范围，不与组织或包含下级组合。 */
export function userOrgScope(treeKey: string, includeDescendants: boolean) {
  return treeKey === UNASSIGNED_KEY
    ? { unassigned: true, includeDescendants: false }
    : { orgId: treeKey, includeDescendants };
}
