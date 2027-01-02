import { useState } from 'react';
import { Button, Flex, Input, InputNumber, Select } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import DeleteOutlined from '@ant-design/icons/DeleteOutlined';
import ListDateFilterValue from '@/domain/common/page/list/ListDateFilterValue';
import { ListFilterField, ListFilterFields } from '@/domain/common/page/list/ListFilterFields';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { isMultiple, isReference } from './billValues';
import BillReferenceInput from './BillReferenceInput';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import {
  listReferenceQuery,
  useListReferenceValue,
  type ListPublication,
} from './useListReferenceLabels';
import BillListPlans from './BillListPlans';
import { filterCount, isNumeric, queryField, ready, type ListSource } from './listModel';
import { listSelectionInputs, type ListReferenceContext } from './listReferenceContext';
import type { BillListFilter } from './listTypes';
import './billListFilters.css';

const labels: Record<string, string> = {
  CONTAINS: '包含',
  NOT_CONTAINS: '不包含',
  EQ: '等于',
  NE: '不等于',
  STARTS_WITH: '开头是',
  ENDS_WITH: '结尾是',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
  GT: '大于',
  GE: '大于等于',
  LT: '小于',
  LE: '小于等于',
  IN: '属于',
  ALL: '包含全部',
  TODAY: '今天',
  THIS_WEEK: '本周',
  THIS_MONTH: '本月',
  LAST_MONTH: '上月',
  PAST_MONTH: '过去一个月',
  PAST_THREE_MONTHS: '过去三个月',
  BETWEEN: '日期区间',
};
function operators(source: ListSource) {
  const field = queryField(source);
  if (isMultiple(field)) return ['IN', 'ALL', 'EMPTY', 'NOT_EMPTY'];
  if (isReference(field)) return ['IN', 'EMPTY', 'NOT_EMPTY'];
  if (field.type === 'BOOLEAN' || field.type === 'ENUM') return ['IN'];
  if (field.type === 'DATE' || field.type === 'DATETIME')
    return [
      'BETWEEN',
      'EQ',
      'TODAY',
      'THIS_WEEK',
      'THIS_MONTH',
      'LAST_MONTH',
      'PAST_MONTH',
      'PAST_THREE_MONTHS',
    ];
  if (isNumeric(field)) return ['EQ', 'NE', 'GT', 'GE', 'LT', 'LE'];
  return ['CONTAINS', 'NOT_CONTAINS', 'EQ', 'NE', 'STARTS_WITH', 'ENDS_WITH', 'EMPTY', 'NOT_EMPTY'];
}
function initial(source: ListSource): BillListFilter {
  return { path: source.path, operator: operators(source)[0]!, values: [] };
}

interface InputProps {
  item: BillListFilter;
  source: ListSource;
  context?: ListReferenceContext;
  published?: ListPublication;
  design?: boolean;
  onChange: (values: string[]) => void;
}

function ReferenceValues({ item, source, published, context, onChange }: InputProps) {
  const client = useQueryClient();
  const resolved = useQuery(listReferenceQuery(published, source, item.values));
  const resolve = useListReferenceValue(published);
  const value = item.values.map((id) => resolve(id, source, resolved));
  return (
    <BillReferenceInput
      scope="LIST"
      field={source.field}
      definition={context?.definition}
      filterValue={listSelectionInputs(context, source, !published)}
      multiple
      published={
        published && {
          objectKey: published.objectKey,
          publishedVersion: published.publishedVersion,
        }
      }
      value={value}
      onChange={(options) => {
        const rows = Array.isArray(options) ? options : options ? [options] : [];
        const ids = rows.map((row) => row.id);
        if (published && ids.length)
          client.setQueryData(listReferenceQuery(published, source, ids).queryKey, rows);
        onChange(ids);
      }}
    />
  );
}

function FilterValue(props: InputProps) {
  const { item, source, design, onChange } = props;
  const field = queryField(source);
  const { values, operator } = item;
  if (!filterCount(operator)) return <span />;
  if (isReference(field)) {
    if (design)
      return (
        <Select
          mode="tags"
          allowClear
          maxTagCount="responsive"
          placeholder="输入引用 ID 后回车"
          value={values}
          onChange={onChange}
        />
      );
    return <ReferenceValues {...props} />;
  }
  if (field.type === 'DATE' || field.type === 'DATETIME') {
    return (
      <ListDateFilterValue
        range={operator === 'BETWEEN'}
        showTime={field.type === 'DATETIME'}
        values={values}
        onChange={onChange}
      />
    );
  }
  if (operator === 'IN' || operator === 'ALL')
    return (
      <Select
        mode={source.property && field.type === 'ENUM' ? 'tags' : 'multiple'}
        placeholder={source.property && field.type === 'ENUM' ? '输入枚举编码后回车' : undefined}
        allowClear
        maxTagCount="responsive"
        value={values}
        onChange={onChange}
        options={
          field.type === 'BOOLEAN'
            ? [
                { value: 'true', label: '是' },
                { value: 'false', label: '否' },
              ]
            : field.options?.map(({ label, value }) => ({ label, value }))
        }
      />
    );
  if (isNumeric(field))
    return (
      <InputNumber
        stringMode
        value={values[0] ?? null}
        onChange={(value) => onChange(value == null ? [] : [String(value)])}
      />
    );
  return (
    <Input
      allowClear
      value={values[0] ?? ''}
      maxLength={500}
      onChange={(event) => onChange(event.target.value ? [event.target.value] : [])}
    />
  );
}

interface RowsProps {
  sources: ListSource[];
  filters: BillListFilter[];
  /** 另一查询区和表头条件，其余来源取本区当前草稿。 */
  outside?: ListReferenceContext;
  onChange: (next: BillListFilter[]) => void;
  published?: ListPublication;
  design?: boolean;
}

function ConditionRow({
  item,
  source,
  onChange,
  ...props
}: Omit<InputProps, 'onChange'> & { onChange: (item: BillListFilter) => void }) {
  const options = operators(source);
  return (
    <div className="sm-bill-condition">
      {options.length > 1 && (
        <Select
          aria-label="条件"
          options={options.map((value) => ({
            value,
            label: value === 'IN' && isMultiple(source.field) ? '包含任一' : labels[value],
          }))}
          value={item.operator}
          onChange={(operator) => onChange({ ...item, operator, values: [] })}
        />
      )}
      <FilterValue
        item={item}
        source={source}
        {...props}
        onChange={(values) => onChange({ ...item, values })}
      />
    </div>
  );
}

export function BillCommonFilters({ sources, filters, onChange, published, outside }: RowsProps) {
  const context = outside && { ...outside, filters: [...filters, ...outside.filters] };
  return (
    <ListFilterFields>
      {sources.map((source) => {
        const item = filters.find((filter) => filter.path === source.path) ?? initial(source);
        return (
          <ListFilterField key={source.path} label={source.name}>
            <ConditionRow
              item={item}
              source={source}
              context={context}
              published={published}
              onChange={(next) =>
                onChange([...filters.filter((filter) => filter.path !== source.path), next])
              }
            />
          </ListFilterField>
        );
      })}
    </ListFilterFields>
  );
}

interface EditorProps extends RowsProps {
  commonDefaults?: string[];
  title: string;
  onCancel: () => void;
  defaultFilters?: BillListFilter[];
}

/** 设计、固定条件和用户方案复用同一份类型化编辑器。窗口内的取消操作不修改外部查询。 */
export function BillFilterEditor({
  title,
  sources,
  filters,
  outside,
  onChange,
  onCancel,
  published,
  design,
  defaultFilters,
  commonDefaults,
}: EditorProps) {
  const feedback = useOperationFeedback();
  const [items, setItems] = useState(filters);
  const context = outside && { ...outside, filters: [...items, ...outside.filters] };
  const options = sources.map((source) => ({ value: source.path, label: source.name }));
  const update = (index: number, next: BillListFilter) =>
    setItems(items.map((item, position) => (position === index ? next : item)));
  const allowed = (item: BillListFilter) => {
    const source = sources.find((current) => current.path === item.path);
    return !!source && operators(source).includes(item.operator) && ready(item);
  };
  const valid = () => {
    if (commonDefaults?.some((path) => items.filter((item) => item.path === path).length > 1)) {
      feedback.warning('常用字段只允许一个默认条件，需要多个条件时请放到方案查询');
      return false;
    }
    for (const item of items) {
      const source = sources.find((current) => current.path === item.path);
      if (!source || !allowed(item)) {
        feedback.warning('请完整填写筛选条件');
        return false;
      }
      if (
        design &&
        isReference(queryField(source)) &&
        item.values.some(
          (value) => !/^\d{1,19}$/.test(value) || BigInt(value) > 9223372036854775807n,
        )
      ) {
        feedback.warning('请输入有效的引用 ID');
        return false;
      }
    }
    return true;
  };
  return (
    <AppModal
      open
      title={title}
      onCancel={onCancel}
      width={820}
      footer={
        <>
          <Button onClick={onCancel}>取消</Button>
          <Button
            type="primary"
            onClick={() => {
              if (valid()) onChange(items);
            }}
          >
            {design ? '确定' : '查询'}
          </Button>
        </>
      }
    >
      <Flex vertical gap={10}>
        {published && (
          <BillListPlans
            published={published}
            filters={items}
            onLoad={setItems}
            valid={valid}
            allowed={allowed}
          />
        )}
        {items.map((item, index) => {
          const source = sources.find((current) => current.path === item.path);
          return (
            <div key={index + '-' + item.path} className="sm-bill-condition-line">
              <Select
                aria-label="筛选字段"
                value={item.path}
                showSearch={{ optionFilterProp: 'label' }}
                options={options}
                onChange={(path) =>
                  update(index, initial(sources.find((current) => current.path === path)!))
                }
              />
              {source ? (
                <ConditionRow
                  item={item}
                  source={source}
                  context={context}
                  published={published}
                  design={design}
                  onChange={(next) => update(index, next)}
                />
              ) : (
                <span>字段已移除</span>
              )}
              <Button
                type="text"
                aria-label="移除条件"
                icon={<DeleteOutlined />}
                onClick={() => setItems(items.filter((_item, position) => position !== index))}
              />
            </div>
          );
        })}
        <Flex align="center" gap={8}>
          <Select<string>
            className="sm-bill-filter-add"
            value={null}
            placeholder="添加筛选条件"
            options={options}
            showSearch={{ optionFilterProp: 'label' }}
            disabled={items.length >= 20}
            onChange={(path) =>
              setItems([...items, initial(sources.find((source) => source.path === path)!)])
            }
          />
          <Button type="link" onClick={() => setItems([])}>
            清空
          </Button>
          {defaultFilters && (
            <Button type="link" onClick={() => setItems(defaultFilters)}>
              恢复设计默认
            </Button>
          )}
        </Flex>
      </Flex>
    </AppModal>
  );
}
