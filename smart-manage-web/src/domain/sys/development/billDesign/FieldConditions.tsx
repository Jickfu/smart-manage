import { Select } from 'antd';
import type { Condition } from '../billRuntime/fieldTypes';
import { isMultiple } from '../billRuntime/billValues';
import type { BillField } from '../billRuntime/types';
import Property from './Property';
import { RuleValue } from './RuleValue';
import { fieldOptions } from './designOptions';

const operators = {
  EQ: '等于',
  NE: '不等于',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
  CONTAINS: '包含',
};
export default function FieldConditions({
  label,
  fields,
  value,
  onChange,
}: {
  label: string;
  fields: BillField[];
  value?: Condition | null;
  onChange: (next: Condition | null) => void;
}) {
  const source = fields.find((field) => field.id === value?.fieldId);
  const multiple = source && isMultiple(source);
  const allowed = multiple
    ? ['CONTAINS', 'EMPTY', 'NOT_EMPTY']
    : ['EQ', 'NE', 'EMPTY', 'NOT_EMPTY', ...(source?.type === 'TEXT' ? ['CONTAINS'] : [])];
  return (
    <>
      <Property title={label}>
        <Select
          aria-label={label}
          allowClear
          showSearch={{ optionFilterProp: 'label' }}
          placeholder="不限"
          options={fieldOptions(fields)}
          value={value?.fieldId}
          onChange={(fieldId) => onChange(fieldId ? { fieldId, operator: 'NOT_EMPTY' } : null)}
        />
      </Property>
      {source && value && (
        <>
          <Property title="判断方式">
            <Select
              value={value.operator}
              options={Object.entries(operators)
                .filter(([key]) => allowed.includes(key))
                .map(([key, text]) => ({ value: key, label: text }))}
              onChange={(operator: Condition['operator']) =>
                onChange({ fieldId: source.id, operator })
              }
            />
          </Property>
          {!['EMPTY', 'NOT_EMPTY'].includes(value.operator) && (
            <Property title="比较值">
              <RuleValue
                field={source}
                single
                value={value.value}
                onChange={(next) =>
                  onChange({ ...value, value: Array.isArray(next) ? null : next })
                }
              />
            </Property>
          )}
        </>
      )}
    </>
  );
}
