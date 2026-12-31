import { Button, Flex, Select, Typography } from 'antd';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import ConstantInput from './ConstantInput';
import { allowedOperators, selectedRow, type SourceRow } from './mappingModel';
import { useFunctions } from '../formula/useFunctions';
import ValueControl from './ValueControl';
import type { Condition, Filter, Value } from './types';

const names: Record<string, string> = {
  EQ: '等于',
  NE: '不等于',
  GT: '大于',
  GE: '大于等于',
  LT: '小于',
  LE: '小于等于',
  CONTAINS: '包含',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
};
interface Props {
  rows: SourceRow[];
  value?: Filter;
  onChange: (filter?: Filter) => void;
  disabled: boolean;
  required?: boolean;
}

export default function FilterSettings({ rows, value, onChange, disabled, required }: Props) {
  const conditions = value?.conditions ?? [];
  const functions = useFunctions(
    conditions.some((item) => item.left.kind === 'FUNCTION' && !item.left.formula),
  );
  function source(left: Value) {
    const type =
      left.kind === 'FUNCTION'
        ? (left.formula?.returnType ??
          functions.data?.find((item) => item.key === left.key)?.returnType)
        : left.kind === 'PARAMETER'
          ? 'DATE'
          : undefined;
    return type ? { value: left, type, spec: { type } } : selectedRow(rows, left);
  }
  const replace = (items: Condition[]) =>
    onChange(items.length ? { logic: value?.logic ?? 'ALL', conditions: items } : undefined);
  const update = (index: number, next: Condition) =>
    replace(conditions.map((item, position) => (index === position ? next : item)));
  return (
    <Flex vertical gap={8}>
      <Flex align="center" gap={8} wrap>
        <Select
          aria-label="条件关系"
          disabled={disabled || conditions.length < 2}
          value={value?.logic ?? 'ALL'}
          options={[
            { label: '全部满足', value: 'ALL' },
            { label: '任一满足', value: 'ANY' },
          ]}
          onChange={(logic) => onChange({ logic, conditions })}
        />
        <Button
          type="link"
          icon={<PlusOutlined />}
          disabled={disabled || conditions.length >= 20}
          onClick={() => replace([...conditions, { left: { kind: 'FIELD' }, operator: 'EQ' }])}
        >
          添加条件
        </Button>
        {!conditions.length && (
          <Typography.Text type="secondary">
            {required ? '请至少设置一个条件' : '不限制'}
          </Typography.Text>
        )}
      </Flex>
      {!!conditions.length && (
        <EditableDetailTable
          editable={!disabled}
          dataSource={conditions.map((item, key) => ({ ...item, key }))}
          scroll={{ x: 830 }}
          columns={[
            {
              title: '条件来源',
              width: 380,
              render: (_, item, index) => (
                <ValueControl
                  rows={rows}
                  disabled={disabled}
                  value={item.left}
                  onChange={(left) =>
                    update(index, {
                      left,
                      operator: allowedOperators(source(left))[0] ?? 'EQ',
                    })
                  }
                />
              ),
            },
            {
              title: '比较方式',
              width: 128,
              render: (_, item, index) => (
                <Select
                  disabled={disabled}
                  value={item.operator}
                  options={allowedOperators(source(item.left)).map((code) => ({
                    value: code,
                    label: names[code],
                  }))}
                  onChange={(operator) => update(index, { left: item.left, operator })}
                />
              ),
            },
            {
              title: '比较值',
              width: 180,
              render: (_, item, index) => {
                const selected = source(item.left);
                if (!selected || ['EMPTY', 'NOT_EMPTY'].includes(item.operator)) return '—';
                const spec =
                  selected.type === 'MULTI_ENUM'
                    ? { ...selected.spec, type: 'ENUM' }
                    : selected.spec;
                return (
                  <ConstantInput
                    spec={spec}
                    value={item.right}
                    disabled={disabled}
                    onChange={(right) =>
                      update(index, { left: item.left, operator: item.operator, right })
                    }
                  />
                );
              },
            },
            {
              title: '操作',
              width: 72,
              render: (_, item) => (
                <Button
                  disabled={disabled}
                  type="link"
                  danger
                  onClick={() => replace(conditions.filter((_, position) => position !== item.key))}
                >
                  移除
                </Button>
              ),
            },
          ]}
        />
      )}
    </Flex>
  );
}
