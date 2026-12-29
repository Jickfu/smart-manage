import type { Key } from 'react';
import { Tag } from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { memberLimit, memberSelection, resourceName, type Resource } from './members';
import type { Members } from './types';

function resourceColumns(options?: Resource[]) {
  const columns = [
    {
      title: '资源类型',
      dataIndex: 'kind',
      width: 80,
      render: (_value: unknown, item: Resource) => resourceName(item.kind),
    },
    { title: '名称', dataIndex: 'name', width: options ? 175 : 138 },
    { title: '编码', dataIndex: 'key', width: options ? 210 : 160 },
    {
      title: '发布版本',
      dataIndex: 'version',
      width: 80,
      render: (_value: unknown, item: Resource) => (item.missing ? '—' : 'V' + item.version),
    },
    {
      title: '状态',
      dataIndex: 'changed',
      width: 94,
      render: (_value: unknown, item: Resource) => {
        if (item.missing) return <Tag color="error">不可用</Tag>;
        return item.changed ? <Tag color="warning">有新草稿</Tag> : '已发布';
      },
    },
  ];
  // 选择框两侧还有树和已选项，源单据和目标单据在确认后的成员明细中展示。
  if (!options) return columns;
  const labels = new Map(
    options.filter((item) => item.kind === 'BILL').map((item) => [item.key, item.name]),
  );
  return [
    ...columns,
    {
      title: '源单据 → 目标单据',
      dataIndex: 'source',
      render: (_value: unknown, item: Resource) =>
        item.source && item.target
          ? (labels.get(item.source) ?? item.source) +
            ' → ' +
            (labels.get(item.target) ?? item.target)
          : '—',
    },
  ];
}

export function ResourceTable({
  editable,
  options,
  rows,
  selected,
  onSelect,
}: {
  editable: boolean;
  options: Resource[];
  rows: Resource[];
  selected: Key[];
  onSelect: (keys: Key[]) => void;
}) {
  return (
    <EditableDetailTable<Resource>
      editable={editable}
      rowKey="identity"
      columns={resourceColumns(options)}
      dataSource={rows}
      selectedRowKeys={selected}
      onSelectedRowKeysChange={onSelect}
    />
  );
}

export function ResourceSelector({
  application,
  version,
  options,
  rows,
  catalogRevision,
  onChange,
}: {
  application: string;
  version?: number;
  options: Resource[];
  rows: Resource[];
  catalogRevision: number;
  onChange: (next: Members) => void;
}) {
  const feedback = useOperationFeedback();
  return (
    <RefSelector<Resource>
      key={JSON.stringify([version, catalogRevision, application])}
      value={rows}
      mode="tree-table-multiple"
      selectorKey={['app-solution-members', application, catalogRevision]}
      modalTitle="选择方案成员"
      fieldNames={{ key: 'identity', label: 'name' }}
      displayRender={(item) => item.name + '（' + item.key + '）'}
      treeData={[
        {
          key: 'all',
          title: application,
          children: [
            { key: 'BILL', title: '单据' },
            { key: 'RULE', title: '转换规则' },
          ],
        },
      ]}
      defaultTreeKey="all"
      treeFieldNames={{ key: 'key', title: 'title', children: 'children' }}
      fetchFn={async ({ pageNum, pageSize, keyword, parentId }) => {
        const word = keyword?.trim().toLowerCase();
        const all = options.filter(
          (item) =>
            (!parentId || parentId === 'all' || item.kind === parentId) &&
            (!word ||
              [item.key, item.name, item.source, item.target].some((value) =>
                value?.toLowerCase().includes(word),
              )),
        );
        return {
          total: all.length,
          records: all.slice((pageNum - 1) * pageSize, pageNum * pageSize),
        };
      }}
      columns={resourceColumns()}
      onConfirm={(records) => {
        const selected = memberSelection([...records]);
        if (selected.bills.length + selected.rules.length > memberLimit) {
          feedback.warning('包含规则两端单据后，方案成员不能超过 ' + memberLimit + ' 项');
          return false;
        }
      }}
      onChange={(value) => onChange(memberSelection(Array.isArray(value) ? value : []))}
      trigger={<EditSectionActionButton>选择成员</EditSectionActionButton>}
    />
  );
}
