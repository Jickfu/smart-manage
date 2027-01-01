import type { ComponentProps } from 'react';
import RefSelector from '@/domain/common/component/RefSelector';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { resourceLabels, resourceType, type DeliveryResource } from './resources';

// 方案成员与本地发布计划共用同一份目录筛选、跨页选择逻辑。版本和依赖资格仍由各自命令核对。
export function ResourcePicker<Row extends DeliveryResource>({
  application,
  version,
  catalogRevision,
  options,
  rows,
  columns,
  onConfirm,
  onChange,
  extraKeywords,
  title,
  label,
}: {
  application: string;
  version?: number;
  catalogRevision: number;
  options: Row[];
  rows: Row[];
  columns: ComponentProps<typeof RefSelector<Row>>['columns'];
  onConfirm?: (records: readonly Row[]) => boolean | void;
  onChange: (value: Row[]) => void;
  extraKeywords: (item: Row) => (string | null | undefined)[];
  title: string;
  label: string;
}) {
  const types = new Set(options.map(resourceType));
  const selectorKey = [title, application, catalogRevision];
  return (
    <RefSelector<Row>
      key={JSON.stringify([version, ...selectorKey])}
      value={rows}
      mode="tree-table-multiple"
      selectorKey={selectorKey}
      modalTitle={title}
      fieldNames={{ key: 'identity', label: 'name' }}
      displayRender={(item) =>
        item.name + (item.kind === 'FLOW' ? ' V' + item.version : '') + '（' + item.key + '）'
      }
      treeData={[
        {
          key: 'all',
          title: application,
          children: Object.entries(resourceLabels)
            .filter(([key]) => types.has(key as ReturnType<typeof resourceType>))
            .map(([key, name]) => ({ key, title: name })),
        },
      ]}
      defaultTreeKey="all"
      treeFieldNames={{ key: 'key', title: 'title', children: 'children' }}
      fetchFn={async ({ pageNum, pageSize, keyword, parentId }) => {
        const word = keyword?.trim().toLowerCase();
        const all = options.filter(
          (item) =>
            (!parentId || parentId === 'all' || resourceType(item) === parentId) &&
            (!word ||
              [item.key, item.name, ...extraKeywords(item)].some((value) =>
                value?.toLowerCase().includes(word),
              )),
        );
        return {
          total: all.length,
          records: all.slice((pageNum - 1) * pageSize, pageNum * pageSize),
        };
      }}
      columns={columns}
      onConfirm={onConfirm}
      onChange={(value) => onChange(Array.isArray(value) ? value : [])}
      trigger={<EditSectionActionButton>{label}</EditSectionActionButton>}
    />
  );
}
