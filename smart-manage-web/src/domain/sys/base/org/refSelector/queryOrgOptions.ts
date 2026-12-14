import type { OrgOptionVO } from '../types';

/** 按组织编码、名称、完整路径搜索启用且未封存的候选集，父节点不可选时仍可找到有效子节点。 */
export function queryOrgOptions(
  organizations: readonly OrgOptionVO[],
  { pageNum, pageSize, keyword }: { pageNum: number; pageSize: number; keyword?: string },
) {
  const normalizedKeyword = keyword?.trim().toLowerCase();
  const matched = normalizedKeyword
    ? organizations.filter((organization) =>
        [organization.number, organization.name, organization.namePath].some((value) =>
          value.toLowerCase().includes(normalizedKeyword),
        ),
      )
    : organizations;
  const start = (pageNum - 1) * pageSize;
  return {
    records: matched.slice(start, start + pageSize).map((organization) => ({ ...organization })),
    total: matched.length,
  };
}
