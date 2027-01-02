import { useState } from 'react';
import { Button, Input, Select } from 'antd';
import type { BillObjectDetail } from '../billObject/types';
import type { Filter, ReferenceSelection } from '../billRuntime/fieldTypes';
import { visitSelection } from '../billRuntime/referenceTerms';
import { referenceProperties } from '../billRuntime/billValues';
import type { BillDefinition, BillField, BillReferenceProperty } from '../billRuntime/types';
import SelectionDialog from './SelectionDialog';
import { billStatusOptions } from '../billRuntime/listModel';
import { fieldOptions } from './designOptions';
import Property from './Property';
import FieldSelector from './FieldSelector';
import { canFilterBy } from './referenceModel';
import { RuleValue } from './RuleValue';

function FixedFilterValue({
  property,
  detail,
  filter,
  onChange,
}: {
  property?: BillReferenceProperty;
  detail?: BillObjectDetail;
  filter: Filter;
  onChange: (value: string | null) => void;
}) {
  const { attribute, operator, value } = filter;
  if (operator === 'EQ') {
    if (property?.type === 'BOOLEAN' || property?.type === 'DATE' || property?.type === 'DATETIME')
      return (
        <RuleValue
          field={{ id: attribute, key: attribute, name: property.name, type: property.type }}
          value={value}
          onChange={(next) => onChange(next == null ? null : String(next))}
        />
      );
    const options =
      attribute === 'billStatus' && detail?.definitionSource === 'METADATA'
        ? billStatusOptions(detail.operations.includes('WORKFLOW'))
        : detail?.fields.find((item) => 'field:' + item.id === attribute)?.options;
    if (options?.length)
      return (
        <Select
          allowClear
          aria-label="筛选值"
          showSearch={{ optionFilterProp: ['label', 'value'] }}
          popupMatchSelectWidth={280}
          value={value}
          options={options.map((item) => ({
            value: item.value,
            label: item.label + ' · ' + item.value,
          }))}
          onChange={(next) => onChange(next ?? null)}
        />
      );
  }
  return (
    <Input
      aria-label="筛选值"
      value={value ?? ''}
      placeholder={
        attribute === 'billStatus' || property?.type === 'ENUM' ? '状态或选项编码' : '固定值'
      }
      maxLength={255}
      onChange={(event) => onChange(event.target.value)}
    />
  );
}

export default function ReferenceFilter({
  definition,
  saveSelection,
  field,
  fields,
  detail,
  filter,
  update,
}: {
  definition: BillDefinition;
  saveSelection: (selection?: ReferenceSelection) => void;
  field: BillField;
  fields: BillField[];
  detail?: BillObjectDetail;
  filter?: Filter | null;
  update: (next: Filter | null) => void;
}) {
  const [open, setOpen] = useState(false);
  const selection = field.rules?.selection;
  let count = 0;
  visitSelection(selection, () => count++);
  const target = field.target ?? field.type;
  const properties = referenceProperties(field);
  const property = properties.find((item) => item.id === filter?.attribute);
  const typedValue =
    property?.id === 'billStatus' ||
    ['DATE', 'DATETIME', 'BOOLEAN', 'ENUM'].includes(property?.type ?? '');
  const attributes = properties.map((item) => ({
    value: item.id,
    label: item.name,
    path: detail?.fields.find((source) => 'field:' + source.id === item.id)?.key ?? item.id,
  }));
  if (target === 'ORG') attributes.push({ value: 'member', label: '用户有效任职', path: 'member' });
  const member = filter?.attribute === 'member';
  const sources = fields.filter((other) => filter && canFilterBy(other, filter.attribute));
  return (
    <>
      {!selection && (
        <Property title="候选过滤">
          <FieldSelector
            aria-label="候选过滤"
            placeholder="不限"
            allowClear
            value={filter?.attribute}
            options={attributes}
            onChange={(attribute: Filter['attribute']) =>
              update(attribute ? { attribute, operator: 'EQ' } : null)
            }
          />
        </Property>
      )}
      {filter && (
        <>
          {!member && (
            <Property title="匹配方式">
              <Select
                aria-label="匹配方式"
                value={filter.operator}
                options={[
                  { value: 'EQ', label: '等于' },
                  { value: 'CONTAINS', label: '包含' },
                  { value: 'PREFIX', label: '开头为' },
                ]}
                onChange={(operator: Filter['operator']) =>
                  update({
                    ...filter,
                    operator,
                    // 包含和前缀允许输入部分日期或编码，不能将片段带回精确匹配控件。
                    value:
                      typedValue && operator === 'EQ' && filter.operator !== 'EQ'
                        ? null
                        : filter.value,
                  })
                }
              />
            </Property>
          )}
          <Property title={member ? '任职用户' : '筛选来源'}>
            <FieldSelector
              aria-label={member ? '任职用户' : '筛选来源'}
              allowClear={!member}
              placeholder={member ? '选择用户字段' : '使用固定值'}
              options={fieldOptions(sources)}
              value={filter.fieldId}
              onChange={(fieldId) => update({ ...filter, fieldId, value: null })}
            />
          </Property>
          {!member && !filter.fieldId && (
            <Property title="筛选值">
              <FixedFilterValue
                property={property}
                detail={detail}
                filter={filter}
                onChange={(value) => update({ ...filter, value })}
              />
            </Property>
          )}
        </>
      )}
      {!member && (
        <Property title={selection ? '候选过滤' : '高级过滤'}>
          <Button type="link" size="small" aria-label="配置候选过滤" onClick={() => setOpen(true)}>
            {selection ? '已设 ' + count + ' 项条件' : filter ? '转为条件组' : '配置条件组'}
          </Button>
        </Property>
      )}
      {open && (
        <SelectionDialog
          definition={definition}
          field={field}
          detail={detail}
          onCancel={() => setOpen(false)}
          onSave={(next) => {
            saveSelection(next);
            setOpen(false);
          }}
        />
      )}
    </>
  );
}
