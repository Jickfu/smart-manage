import { useId } from 'react';
import { Alert, Descriptions, Form, Spin, Table } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { EditSectionCollapse } from '@/domain/common/page/edit/EditSectionCollapse';
import type { BillObjectDetail, BillObjectField } from '../billObject/types';
import { billSections } from '../billRuntime/billSections';
import { formValuesFor } from '../billRuntime/billValues';
import type { BillDefinition, BillRow } from '../billRuntime/types';
import { usePublishedBill } from '../billRuntime/usePublishedBill';
import type { CandidateData, Simulation } from './types';

interface Props {
  target: BillObjectDetail;
  result: Simulation;
}

/** 仅使用目标准备结果返回的引用投影，不在预览中另查引用或触发默认值计算。 */
function asRow(data: CandidateData): BillRow {
  const labels: Record<string, string> = {};
  for (const [field, options] of Object.entries(data.references)) {
    for (const option of options) {
      const key = Array.isArray(data.values[field]) ? field + '.' + option.id : field;
      labels[key + '.name'] = option.name;
      if (option.number) labels[key + '.number'] = option.number;
      for (const [property, value] of Object.entries(option.properties ?? {})) {
        if (value != null) labels[key + '.' + property] = value;
      }
    }
  }
  return { values: data.values, labels };
}

function candidateValues(definition: BillDefinition, result: Simulation) {
  const [head, ...entries] = definition.entities;
  if (!head || !result.head) return;
  return {
    number: '创建时生成',
    bizDate: result.bizDate,
    values: formValuesFor(head, asRow(result.head)),
    entries: Object.fromEntries(
      entries.map((entity) => [
        entity.key,
        (result.entries[entity.key] ?? []).map((row) => ({
          values: formValuesFor(entity, asRow(row)),
        })),
      ]),
    ),
  };
}

function MetadataBill({ target, result }: Props) {
  const id = useId();
  const query = usePublishedBill(target.objectKey.replaceAll('.', '/'));
  if (query.error) return <RequestErrorState error={query.error} onRetry={() => query.refetch()} />;
  if (!query.data || query.isFetching) return <Spin />;
  if (query.data.publishedVersion !== target.version)
    return <Alert type="warning" showIcon title="目标布局版本已变化，请刷新依赖后重新试算。" />;
  const { definition } = query.data;
  const sections = billSections(definition, undefined, {
    objectKey: target.objectKey,
    publishedVersion: target.version,
  });
  return (
    <div className="sm-bill-preview-body" data-width="auto">
      <Form
        name={'candidate-' + id}
        layout="vertical"
        variant="underlined"
        className="sm-edit-form sm-edit-form--view"
        disabled
        initialValues={candidateValues(definition, result)}
      >
        <EditSectionCollapse
          defaultActiveKeys={sections
            .filter((section) => !section.defaultCollapsed)
            .map((section) => section.key)}
          items={sections.map((section) => ({
            key: section.key,
            label: section.label,
            collapsible: section.collapsible,
            forceRender: section.defaultCollapsed,
            children: section.content(false),
          }))}
        />
      </Form>
    </div>
  );
}

function fieldValue(field: BillObjectField, row: CandidateData) {
  const value = row.values[field.key];
  if (value == null) return '—';
  if (typeof value === 'boolean') return value ? '是' : '否';
  const text = (item: string) =>
    row.references[field.key]?.find((option) => option.id === item)?.name ??
    field.options.find((option) => option.value === item)?.label ??
    item;
  return Array.isArray(value) ? value.map(text).join('、') : text(value);
}

export default function CandidateBill({ target, result }: Props) {
  const head = result.head;
  if (!head) return null;
  if (target.definitionSource === 'METADATA')
    return <MetadataBill target={target} result={result} />;
  return (
    <EditSectionCollapse
      defaultActiveKeys={['head', ...target.entries.map((entry) => entry.id)]}
      items={[
        {
          key: 'head',
          label: target.name,
          children: (
            <Descriptions
              size="small"
              items={[
                { key: 'number', label: '编码', children: '创建时生成' },
                { key: 'bizDate', label: '业务日期', children: result.bizDate },
                ...target.fields.map((field) => ({
                  key: field.id,
                  label: field.name,
                  children: fieldValue(field, head),
                })),
              ]}
            />
          ),
        },
        ...target.entries.map((entry) => ({
          key: entry.id,
          label: entry.name,
          children: (
            <Table
              size="small"
              rowKey="index"
              pagination={false}
              scroll={{ x: 'max-content' }}
              dataSource={(result.entries[entry.key] ?? []).map((row, index) => ({
                ...row,
                index,
              }))}
              columns={entry.fields.map((field) => ({
                key: field.id,
                title: field.name,
                width: 160,
                ellipsis: true,
                render: (_value: unknown, row: CandidateData) => fieldValue(field, row),
              }))}
            />
          ),
        })),
      ]}
    />
  );
}
