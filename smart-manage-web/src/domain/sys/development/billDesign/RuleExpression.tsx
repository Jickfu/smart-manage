import { useState } from 'react';
import { Button, Flex, Input, Select, Typography } from 'antd';
import type { RuleValue as Expression } from '../billRuntime/businessRules';
import { bindRuleExpression, sourceFields, type RuleColumn } from './ruleOptions';
import type { BillField } from '../billRuntime/types';
import FunctionPicker from '../formula/FunctionPicker';
import { scalarLabel, versionSignature, type FormulaSignature } from '../formula/types';
import { RuleValue } from './RuleValue';

const kinds = {
  FIELD: '字段',
  LITERAL: '固定值',
  FUNCTION: '函数',
  SUM: '明细合计',
  FIRST: '首行取值',
  COUNT: '明细行数',
};
const numeric = ['DECIMAL', 'INTEGER'];

interface Props {
  target: RuleColumn;
  type: string;
  columns: RuleColumn[];
  functions: FormulaSignature[];
  value: Expression;
  depth?: number;
  onTyping?: (editing: boolean) => void;
  onChange: (next: Expression) => void;
}

export default function RuleExpression({
  target,
  type,
  columns,
  functions,
  value,
  depth = 0,
  onTyping,
  onChange,
}: Props) {
  const [text, setText] = useState<string>();
  const [error, setError] = useState<string>();
  const head = target.entity.key === 'head';
  const items = (Object.keys(kinds) as Expression['kind'][]).filter((kind) => {
    if (kind === 'FUNCTION') return depth < 6;
    if (kind === 'FIELD' || kind === 'LITERAL') return true;
    return (
      head &&
      columns.some((item) => item.entity.key !== 'head') &&
      (kind === 'FIRST' || (kind === 'SUM' ? numeric.includes(type) : type === 'INTEGER'))
    );
  });
  const sources = sourceFields(
    columns.filter(
      ({ entity, field }) =>
        field.id !== target.field.id &&
        (value.kind === 'FIELD'
          ? entity.key === 'head' || target.entity === entity
          : entity.key !== 'head'),
    ),
  ).filter(
    (option) =>
      (value.kind === 'FIELD' || !option.property) &&
      (value.kind === 'COUNT' || option.field.type === type),
  );
  const signature = value.formula
    ? versionSignature(value.formula)
    : functions.find((item) => item.key === value.key);
  const options = functions.filter((item) => item.returnType === type);

  return (
    <Flex vertical gap={8}>
      {!depth && (
        <Flex justify="end">
          {text === undefined ? (
            <Button
              type="link"
              size="small"
              onClick={() => {
                onTyping?.(true);
                setText('');
              }}
            >
              输入表达式
            </Button>
          ) : (
            <Button
              type="link"
              size="small"
              onClick={() => {
                onTyping?.(false);
                setText(undefined);
                setError(undefined);
              }}
            >
              取消录入
            </Button>
          )}
        </Flex>
      )}
      {text !== undefined && (
        <Flex vertical gap={4}>
          <Input.TextArea
            aria-label="取值表达式"
            value={text}
            maxLength={1024}
            autoSize={{ minRows: 2, maxRows: 6 }}
            placeholder="按 实体键.字段键 取值，例如 daysBetween.v1(head.startDate, head.endDate)"
            onChange={(event) => {
              setText(event.target.value);
              setError(undefined);
            }}
          />
          <Flex justify="space-between" align="center">
            <Typography.Text type={error ? 'danger' : 'secondary'}>
              {error ?? '可用 sum、first、count 汇总明细，文本用单引号包围'}
            </Typography.Text>
            <Button
              size="small"
              onClick={() => {
                const result = bindRuleExpression(text, columns, target, functions);
                if (!result.value) {
                  setError(result.error);
                  return;
                }
                onChange(result.value);
                onTyping?.(false);
                setText(undefined);
                setError(undefined);
              }}
            >
              转为结构化取值
            </Button>
          </Flex>
        </Flex>
      )}
      <div className="sm-bd-rule-source">
        <Select
          aria-label="取值方式"
          value={value.kind}
          options={items.map((kind) => ({ value: kind, label: kinds[kind] }))}
          onChange={(kind) => onChange({ kind })}
        />
        {value.kind === 'LITERAL' ? (
          <RuleValue
            field={{ ...target.field, type: type as BillField['type'] }}
            value={value.literal}
            onChange={(literal) =>
              onChange({ kind: 'LITERAL', literal: Array.isArray(literal) ? null : literal })
            }
          />
        ) : value.kind === 'FUNCTION' ? (
          <FunctionPicker
            snapshot={value.formula}
            functions={options}
            returnType={type}
            value={value.key ?? undefined}
            onChange={(item) =>
              onChange({
                kind: 'FUNCTION',
                key: item.key,
                formula: item.formula,
                arguments: item.parameters.map(() => ({ kind: 'FIELD' })),
              })
            }
          />
        ) : (
          <Select
            aria-label="来源字段"
            showSearch={{ optionFilterProp: 'label' }}
            placeholder="选择来源字段"
            options={sources.map(({ value, label }) => ({ value, label }))}
            value={
              value.property ? value.fieldId + '/' + value.property : (value.fieldId ?? undefined)
            }
            onChange={(key) => {
              const source = sources.find((item) => item.value === key);
              if (source)
                onChange({ kind: value.kind, fieldId: source.fieldId, property: source.property });
            }}
          />
        )}
      </div>
      {value.kind === 'FUNCTION' && signature && (
        <div className="sm-bd-rule-params">
          <Typography.Text type="secondary">
            {signature.description} · 返回{scalarLabel(signature.returnType)} · 空参数返回空值
          </Typography.Text>
          {signature.parameters.map((param, index) => (
            <div key={param.key}>
              <div>
                {param.name} · {scalarLabel(param.type)}
              </div>
              <RuleExpression
                target={target}
                type={param.type}
                columns={columns}
                functions={functions}
                depth={depth + 1}
                value={value.arguments?.[index] ?? { kind: 'FIELD' }}
                onChange={(next) => {
                  const args = signature.parameters.map((_parameter, position) =>
                    position === index
                      ? next
                      : (value.arguments?.[position] ?? { kind: 'FIELD' as const }),
                  );
                  onChange({ ...value, arguments: args });
                }}
              />
            </div>
          ))}
        </div>
      )}
    </Flex>
  );
}
