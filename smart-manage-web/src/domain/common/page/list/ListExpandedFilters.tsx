import { Input, Select } from 'antd';
import { BeijingDatePicker as DatePicker } from '@/domain/common/component/BeijingDatePicker';
import { DATE_FORMAT, parseBeijingTime } from '@/domain/common/component/beijingTime';
import { ListFilterFields, ListFilterField } from './ListFilterFields';
import {
  getStringInputFilter,
  resolveListFilterOptions,
  type ListColumnFeatures,
  type ListFilterCondition,
} from './listQuery';

interface Props {
  features: ListColumnFeatures;
  fields: readonly string[];
  filters: ListFilterCondition[];
  onChange: (filters: ListFilterCondition[]) => void;
  children?: React.ReactNode;
}

/** 列表展开区的预置业务条件；复用列筛选协议和公共响应式布局。 */
export default function ListExpandedFilters({
  features,
  fields,
  filters,
  onChange,
  children,
}: Props) {
  const filterFeatures = fields.flatMap((field) => {
    const feature = features[field];
    return feature?.filter ? [[field, feature] as const] : [];
  });
  const update = (field: string, condition?: ListFilterCondition) => {
    const others = filters.filter((item) => item.field !== field);
    onChange(condition ? [...others, condition] : others);
  };

  return (
    <ListFilterFields>
      {filterFeatures.map(([field, feature]) => {
        const config = feature.filter!;
        const applied = filters.find((item) => item.field === field && item.type === config.type);
        const controlKey = `${field}-${JSON.stringify(applied ?? null)}`;
        let control: React.ReactNode;
        if (config.type === 'enum' || config.type === 'boolean') {
          const options = resolveListFilterOptions(config.type, config.options);
          control = (
            <Select
              mode="multiple"
              allowClear
              maxTagCount="responsive"
              placeholder={`请选择${feature.label}`}
              value={applied?.values}
              options={options}
              onChange={(values) =>
                update(
                  field,
                  values.length ? { field, type: config.type, operator: 'IN', values } : undefined,
                )
              }
            />
          );
        } else if (config.type === 'date') {
          const range = applied?.operator === 'BETWEEN' ? applied.values?.map(String) : undefined;
          control = (
            <DatePicker.RangePicker
              allowClear
              value={
                range?.length === 2
                  ? [
                      parseBeijingTime(range[0]!, DATE_FORMAT),
                      parseBeijingTime(range[1]!, DATE_FORMAT),
                    ]
                  : null
              }
              onChange={(dates) =>
                update(
                  field,
                  dates?.[0] && dates[1]
                    ? {
                        field,
                        type: 'date',
                        operator: 'BETWEEN',
                        values: [dates[0].format('YYYY-MM-DD'), dates[1].format('YYYY-MM-DD')],
                      }
                    : undefined,
                )
              }
            />
          );
        } else {
          const inputFilter = config.type === 'string' ? getStringInputFilter(applied) : applied;
          const inputValue = String(inputFilter?.value ?? '');
          const operator =
            inputFilter?.operator ??
            (config.type === 'number' ? 'EQ' : (config.defaultOperator ?? 'CONTAINS'));
          control = (
            <Input
              key={controlKey}
              allowClear
              inputMode={config.type === 'number' ? 'decimal' : undefined}
              defaultValue={inputValue}
              placeholder={`请输入${feature.label}`}
              onBlur={(event) => {
                const value = event.target.value.trim();
                // 未修改就离开时保留表头的无值条件、当前页和跨页勾选。
                if (value === inputValue) return;
                update(
                  field,
                  value
                    ? {
                        field,
                        type: config.type,
                        operator,
                        value,
                      }
                    : undefined,
                );
              }}
              onPressEnter={(event) => event.currentTarget.blur()}
            />
          );
        }
        return (
          <ListFilterField label={feature.label} key={field}>
            {control}
          </ListFilterField>
        );
      })}
      {children}
    </ListFilterFields>
  );
}
