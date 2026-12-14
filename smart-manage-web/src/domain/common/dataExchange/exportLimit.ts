import type { PageNoticeConfig } from '@/domain/common/component/PageNotice';

export const EXPORT_LIMIT = 10000;

/** 有勾选时仅限制选中集；未勾选时按当前筛选总数判断。展开后的实际行数由服务端校验。 */
export function getExportLimitNotice(
  selected: number,
  total: number,
): PageNoticeConfig | undefined {
  const count = selected || total;
  if (count <= EXPORT_LIMIT) return undefined;
  return {
    key: 'export-limit',
    type: 'warning',
    title: `单次最多导出 ${EXPORT_LIMIT} 条，当前${selected ? '已选' : '筛选结果为'} ${count} 条`,
  };
}
