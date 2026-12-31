import { Button, Flex, Input, Select, Tag, Typography } from 'antd';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import ScalarInput from './ScalarInput';
import {
  scalarLabel,
  typeOptions,
  type FormulaDraft,
  type FormulaExample,
  type FormulaParameter,
  type FormulaResult,
  type Scalar,
} from './types';

interface TableProps {
  draft: FormulaDraft;
  disabled: boolean;
  update: (change: Partial<FormulaDraft>) => void;
}

export function ParameterTable({ draft, disabled, update }: TableProps) {
  const { parameters, tests } = draft;
  function change(index: number, patch: Partial<FormulaParameter>) {
    update({
      parameters: parameters.map((item, position) =>
        index === position ? { ...item, ...patch } : item,
      ),
      ...(patch.type
        ? {
            tests: tests.map((test) => ({
              ...test,
              arguments: test.arguments.map((item, position) => (index === position ? null : item)),
            })),
          }
        : {}),
    });
  }
  function remove(index: number) {
    update({
      parameters: parameters.filter((_, position) => index !== position),
      tests: tests.map((test) => ({
        ...test,
        arguments: test.arguments.filter((_, position) => index !== position),
      })),
    });
  }
  function add() {
    update({
      parameters: [...parameters, { key: '', name: '', type: 'DECIMAL' }],
      tests: tests.map((test) => ({ ...test, arguments: [...test.arguments, null] })),
    });
  }
  return (
    <>
      <Flex justify="space-between" align="center">
        <Typography.Text>输入参数</Typography.Text>
        {!disabled && (
          <Button type="link" disabled={parameters.length >= 16} onClick={add}>
            添加参数
          </Button>
        )}
      </Flex>
      <EditableDetailTable
        editable={!disabled}
        dataSource={parameters.map((item, index) => ({ ...item, position: index }))}
        rowKey="position"
        columns={[
          {
            title: '编码',
            width: 235,
            render: (_, item, index) =>
              disabled ? (
                item.key
              ) : (
                <Input
                  aria-label="参数编码"
                  value={item.key}
                  maxLength={40}
                  onChange={(event) => change(index, { key: event.target.value })}
                />
              ),
          },
          {
            title: '名称',
            width: 235,
            render: (_, item, index) =>
              disabled ? (
                item.name
              ) : (
                <Input
                  aria-label="参数名称"
                  value={item.name}
                  maxLength={40}
                  onChange={(event) => change(index, { name: event.target.value })}
                />
              ),
          },
          {
            title: '类型',
            width: 166,
            render: (_, item, index) =>
              disabled ? (
                scalarLabel(item.type)
              ) : (
                <Select
                  aria-label="参数类型"
                  className="sm-edit-control-full"
                  value={item.type}
                  options={typeOptions}
                  onChange={(type) => change(index, { type })}
                />
              ),
          },
          ...(!disabled
            ? [
                {
                  title: '操作',
                  width: 82,
                  render: (_: unknown, item: { position: number }) => (
                    <Button type="link" size="small" danger onClick={() => remove(item.position)}>
                      移除
                    </Button>
                  ),
                },
              ]
            : []),
        ]}
      />
    </>
  );
}

function display(value: Scalar) {
  if (value === null) return '空值';
  if (value === '') return '空文本';
  if (typeof value === 'boolean') return value ? '是' : '否';
  return value;
}

export function ExampleTable({
  draft,
  disabled,
  update,
  results,
}: TableProps & { results?: FormulaResult[] }) {
  const { parameters, tests } = draft;
  const change = (index: number, patch: Partial<FormulaExample>) =>
    update({
      tests: tests.map((item, position) => (index === position ? { ...item, ...patch } : item)),
    });
  const rows = tests.map((test, index) => ({ ...test, position: index, result: results?.[index] }));
  type Row = (typeof rows)[number];
  return (
    <>
      <Flex justify="space-between" align="center">
        <Typography.Text>试算用例 · 发布前至少填写一组，期望值可选</Typography.Text>
        <Button
          type="link"
          disabled={disabled || tests.length >= 10}
          onClick={() => update({ tests: [...tests, { arguments: parameters.map(() => null) }] })}
        >
          添加用例
        </Button>
      </Flex>
      <EditableDetailTable<Row>
        editable={!disabled}
        dataSource={rows}
        rowKey="position"
        columns={[
          ...parameters.map((parameter, index) => ({
            key: 'input' + index,
            title: parameter.name || parameter.key || '参数 ' + (index + 1),
            width: 180,
            render: (_: unknown, row: Row) => (
              <ScalarInput
                disabled={disabled}
                type={parameter.type}
                value={row.arguments[index]}
                maxLength={1024}
                onChange={(value) =>
                  change(row.position, {
                    arguments: parameters.map((_, position) =>
                      position === index ? (value ?? null) : (row.arguments[position] ?? null),
                    ),
                  })
                }
              />
            ),
          })),
          {
            title: '期望值',
            width: 180,
            render: (_, row) => (
              <ScalarInput
                disabled={disabled}
                type={draft.returnType}
                value={row.expected}
                placeholder={row.expected === '' ? '空文本' : '不比较'}
                maxLength={1024}
                onChange={(value) => change(row.position, { expected: value })}
              />
            ),
          },
          {
            title: '实际结果',
            width: 190,
            ellipsis: true,
            render: (_, row) =>
              row.result && (
                <>
                  {row.result.matches != null && (
                    <Tag color={row.result.matches ? 'success' : 'error'}>
                      {row.result.matches ? '符合' : '不符'}
                    </Tag>
                  )}
                  {display(row.result.actual)}
                </>
              ),
          },
          {
            title: '操作',
            width: draft.returnType === 'TEXT' && !disabled ? 172 : 82,
            fixed: 'right',
            render: (_, row) => (
              <Flex align="center" justify="end">
                {draft.returnType === 'TEXT' && !disabled && (
                  <Button
                    type="link"
                    size="small"
                    onClick={() =>
                      change(row.position, { expected: row.expected == null ? '' : undefined })
                    }
                  >
                    {row.expected == null ? '比较空文本' : '取消比较'}
                  </Button>
                )}
                <Button
                  type="link"
                  size="small"
                  danger
                  disabled={disabled}
                  onClick={() =>
                    update({ tests: tests.filter((_, position) => position !== row.position) })
                  }
                >
                  移除
                </Button>
              </Flex>
            ),
          },
        ]}
      />
    </>
  );
}
