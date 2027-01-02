import type { Key } from 'react';
import { Select } from 'antd';
import { ResourcePicker } from '../delivery/ResourcePicker';
import { resourceColumns } from '../delivery/resourceColumns';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import {
  memberSelection,
  resourceDependencies,
  selectedResources,
  selectionError,
  type Resource,
} from './members';
import type { MemberScope } from './memberScope';
import type { Members } from './types';

type ChangeFlow = (replacement: Resource) => void;

function solutionColumns(options: Resource[], inSelector: boolean, changeFlow?: ChangeFlow) {
  const names = new Map(options.map((item) => [item.identity, item.name]));
  return resourceColumns<Resource>(inSelector, {
    hint: (item) => {
      const links = resourceDependencies(item);
      if (!links.length) return;
      return links
        .map(({ key, kind, scope }) => {
          const label = names.get(kind + ':' + key) ?? key;
          if (scope === 'code') return '包外代码单据 ' + label;
          return (scope === 'required' ? '同时加入 ' : '引用 ') + label;
        })
        .join('、');
    },
    version: (item, label) => {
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
  });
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
  rows: MemberScope['rows'];
  selected: Key[];
  onSelect: (keys: Key[]) => void;
  onVersionChange: ChangeFlow;
}) {
  return (
    <EditableDetailTable<Resource>
      editable={editable}
      rowKey="identity"
      columns={[
        ...solutionColumns(options, false, editable ? onVersionChange : undefined),
        { title: '选入依据', dataIndex: 'reason', width: 220, ellipsis: true },
        { title: '依赖资源', dataIndex: 'dependencies', ellipsis: true },
      ]}
      scroll={{ x: 1200 }}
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
    <ResourcePicker
      application={application}
      title="选择方案成员"
      label="选择成员"
      version={version}
      catalogRevision={catalogRevision}
      rows={rows}
      options={options.filter((item) => !item.managedElsewhere)}
      extraKeywords={(item) => [
        item.source,
        item.target,
        ...(item.rules ?? []),
        ...(item.references ?? []),
      ]}
      columns={solutionColumns(options, true)}
      onConfirm={(records) => {
        if (!records.length) return;
        const next = memberSelection(records, options);
        const issue = selectionError(selectedResources(options, next));
        if (issue) {
          feedback.warning(issue);
          return false;
        }
      }}
      onChange={(value) => onChange(memberSelection(value, options))}
    />
  );
}
