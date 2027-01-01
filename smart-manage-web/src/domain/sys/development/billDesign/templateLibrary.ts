import type { MasterDataSettings, ObjectKind } from '../billRuntime/types';
import type { BillTemplate, CopyOption } from './templateApi';
import { validTable } from '../delivery/validTable';

/** 创建和模板更新共用校验。更新允许覆盖新分录的建议表名，不能更改已有草稿中的表。 */
export function entityTables(
  domain: string | undefined,
  existing: (string | null | undefined)[],
  additions: { id: string; name: string; tableName: string }[],
  overrides: Record<string, string>,
) {
  const occupied = new Set(existing);
  return additions.map((section) => {
    const target = overrides[section.id] ?? section.tableName;
    let error: string | undefined;
    if (!validTable(domain, target)) error = '使用领域前缀和小写表名，最多 50 位';
    else if (occupied.has(target)) error = '实体表名不能重复';
    occupied.add(target);
    return { id: section.id, name: section.name, target, error };
  });
}

export type LibraryMode = 'templates' | 'system' | 'copy';
interface LibraryEntry {
  number: string;
  name: string;
  objectKind: ObjectKind;
  description?: string;
}
export type SystemTemplate = LibraryEntry & {
  entries?: boolean;
  structure?: MasterDataSettings['structure'];
};
export type LibraryRow =
  | SystemTemplate
  | BillTemplate
  | (LibraryEntry & { publishedVersion: number });

export const systemTemplates: SystemTemplate[] = [
  {
    number: 'bill',
    name: '普通单据',
    objectKind: 'BILL',
    description: '单据头、基本信息和保存操作',
  },
  {
    number: 'bill_entry',
    name: '带分录单据',
    objectKind: 'BILL',
    entries: true,
    description: '单据头、基本信息、明细表格和保存操作',
  },
  ...(['FLAT', 'TREE', 'GROUPED'] as const).map((structure) => ({
    number: 'master_' + structure.toLowerCase(),
    objectKind: 'MASTER_DATA' as const,
    structure,
    name: { FLAT: '普通', TREE: '树形', GROUPED: '分组' }[structure] + '基础资料',
    description:
      structure === 'GROUPED' ? '使用已有树形资料作为分组' : '名称字段、保存、启用和停用操作',
  })),
];

export function copyRow(item: CopyOption): LibraryRow {
  return {
    number: item.objectKey,
    name: item.name,
    objectKind: item.objectKind,
    publishedVersion: item.publishedVersion,
  };
}
export function inCoverage(template: BillTemplate, application: string) {
  const owner = template.sourceKey.slice(0, template.sourceKey.lastIndexOf('.'));
  return (
    template.coverage === 'ALL' ||
    (template.coverage === 'APPLICATION'
      ? owner === application
      : owner.split('.')[0] === application.split('.')[0])
  );
}

export function copySource(row: LibraryRow, revision?: number) {
  if ('revision' in row) return { number: row.number, revision: revision ?? row.revision };
  if ('publishedVersion' in row) return { sourceKey: row.number, revision: row.publishedVersion };
}
