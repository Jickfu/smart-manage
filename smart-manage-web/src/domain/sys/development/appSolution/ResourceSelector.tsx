import type { Key } from 'react';
import { Select, Tag, Tooltip } from 'antd';
import RefSelector from '@/domain/common/component/RefSelector';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import {
  memberSelection,
  resourceLabels,
  resourceName,
  resourceType,
  selectedResources,
  selectionError,
  type Resource,
} from './members';
import type { Members } from './types';

type ChangeFlow = (replacement: Resource) => void;

function resourceColumns(options: Resource[], inSelector: boolean, changeFlow?: ChangeFlow) {
  const names = new Map(options.map((item) => [item.identity, item.name]));
  function dependencies(item: Resource) {
    if (item.references?.length) {
      return item.references.map((key) => names.get('BILL:' + key) ?? key).join('、');
    }
    if (!item.source) return '—';
    const endpoint = (key: string) =>
      key === item.codeKey ? key + '（包外代码单据）' : (names.get('BILL:' + key) ?? key);
    const source = endpoint(item.source);
    if (item.target) return source + ' → ' + endpoint(item.target);
    return [source, ...(item.rules ?? []).map((key) => names.get('RULE:' + key) ?? key)].join('、');
  }
  const columns = [
    {
      title: '资源类型',
      dataIndex: 'kind',
      width: 80,
      render: (_value: unknown, item: Resource) => resourceName(item),
    },
    {
      title: '名称',
      dataIndex: 'name',
      width: inSelector ? undefined : 175,
      render: (_value: unknown, item: Resource) =>
        inSelector && (item.source || item.references?.length) ? (
          <Tooltip title={(item.source ? '同时加入 ' : '引用 ') + dependencies(item)}>
            {item.name}
          </Tooltip>
        ) : (
          item.name
        ),
    },
    { title: '编码', dataIndex: 'key', width: inSelector ? 158 : 210 },
    {
      title: '发布版本',
      dataIndex: 'version',
      width: inSelector ? 80 : 106,
      render: (_value: unknown, item: Resource) => {
        const label = item.version ? 'V' + item.version : '—';
        if (item.kind !== 'FLOW' || !changeFlow) return label;
        const versions = options.filter(
          (option) => option.kind === 'FLOW' && option.key === item.key,
        );
        if (!versions.length || (!item.missing && versions.length === 1)) return label;
        return (
          <Select
            aria-label={item.name + '发布版本'}
            variant="underlined"
            value={label}
            options={versions.map((option) => ({ value: 'V' + option.version }))}
            onChange={(value) => {
              const next = versions.find((option) => 'V' + option.version === value);
              if (next) changeFlow(next);
            }}
          />
        );
      },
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
  if (inSelector) return columns;
  return [
    ...columns,
    {
      title: '依赖资源',
      dataIndex: 'source',
      render: (_value: unknown, item: Resource) => dependencies(item),
    },
  ];
}

export function ResourceTable({
  editable,
  options,
  rows,
  selected,
  onSelect,
  onVersionChange,
}: {
  editable: boolean;
  options: Resource[];
  rows: Resource[];
  selected: Key[];
  onSelect: (keys: Key[]) => void;
  onVersionChange: ChangeFlow;
}) {
  return (
    <EditableDetailTable<Resource>
      editable={editable}
      rowKey="identity"
      columns={resourceColumns(options, false, editable ? onVersionChange : undefined)}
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
      displayRender={(item) =>
        item.name + (item.kind === 'FLOW' ? ' V' + item.version : '') + '（' + item.key + '）'
      }
      treeData={[
        {
          key: 'all',
          title: application,
          children: [
            { key: 'BILL', title: resourceLabels.BILL },
            ...(options.some((item) => item.objectKind === 'MASTER_DATA')
              ? [{ key: 'MASTER_DATA', title: resourceLabels.MASTER_DATA }]
              : []),
            { key: 'RULE', title: resourceLabels.RULE },
            ...(options.some((item) => item.kind === 'REPORT')
              ? [{ key: 'REPORT', title: resourceLabels.REPORT }]
              : []),
            ...(options.some((item) => item.kind === 'FLOW')
              ? [{ key: 'FLOW', title: resourceLabels.FLOW }]
              : []),
          ],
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
              [
                item.key,
                item.name,
                item.source,
                item.target,
                ...(item.rules ?? []),
                ...(item.references ?? []),
              ].some((value) => value?.toLowerCase().includes(word))),
        );
        return {
          total: all.length,
          records: all.slice((pageNum - 1) * pageSize, pageNum * pageSize),
        };
      }}
      columns={resourceColumns(options, true)}
      onConfirm={(records) => {
        if (!records.length) return;
        const next = memberSelection(records, options);
        const issue = selectionError(selectedResources(options, next));
        if (issue) {
          feedback.warning(issue);
          return false;
        }
      }}
      onChange={(value) => onChange(memberSelection(Array.isArray(value) ? value : [], options))}
      trigger={<EditSectionActionButton>选择成员</EditSectionActionButton>}
    />
  );
}
