import { useState } from 'react';
import { Button, Flex, Input, Select, Typography } from 'antd';
import type { RuleValue as Expression } from '../billRuntime/businessRules';
import {
  bindRuleExpression,
  ruleCanAggregate,
  ruleCanRead,
  sourceFields,
  type RuleColumn,
} from './ruleOptions';
import type { BillField } from '../billRuntime/types';
import FunctionPicker from '../formula/FunctionPicker';
import {
  scalarLabel,
  scalarTypes,
  versionSignature,
  type FormulaSignature,
} from '../formula/types';
import { useExpressionInsertion } from '../formula/useExpressionInsertion';
import { RuleValue } from './RuleValue';
import FieldSelector from './FieldSelector';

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

function expressionFields(columns: RuleColumn[], target: RuleColumn, aggregate = false) {
  return sourceFields(
    columns.filter(
      ({ entity, field }) =>
        field.id !== target.field.id &&
        (aggregate ? ruleCanAggregate(target.entity, entity) : ruleCanRead(target.entity, entity)),
    ),
  );
}

function ExpressionInput({
  target,
  columns,
  functions,
  onChange,
}: Pick<Props, 'target' | 'columns' | 'functions' | 'onChange'>) {
  const [text, setText] = useState('');
  const [error, setError] = useState<string>();
  const { editor, insert } = useExpressionInsertion(text, (next) => {
    setText(next);
    setError(undefined);
  });
  const choices = expressionFields(columns, target).filter((item) =>
    Object.hasOwn(scalarTypes, item.field.type),
  );
  return (
    <Flex vertical gap={4}>
      <FieldSelector
        aria-label="插入字段路径"
        placeholder="插入字段或引用属性"
        options={choices.map(({ label, path }) => ({ label, value: path }))}
        onChange={insert}
      />
      <Input.TextArea
        {...editor}
        aria-label="取值表达式"
        autoSize={{ minRows: 2, maxRows: 6 }}
        placeholder="例如 daysBetween.v1(head.startDate, head.endDate)"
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
          }}
        >
          转为结构化取值
        </Button>
      </Flex>
    </Flex>
  );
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
  const [typing, setTyping] = useState(false);
  function editText(active: boolean) {
    onTyping?.(active);
    setTyping(active);
  }
  if (typing)
    return (
      <Flex vertical gap={8}>
        <Flex justify="end">
          <Button type="link" size="small" onClick={() => editText(false)}>
            取消录入
          </Button>
        </Flex>
        <ExpressionInput
          target={target}
          columns={columns}
          functions={functions}
          onChange={(next) => {
            onChange(next);
            editText(false);
          }}
        />
      </Flex>
    );
  const items = (Object.keys(kinds) as Expression['kind'][]).filter((kind) => {
    if (kind === 'FUNCTION') return depth < 6;
    if (kind === 'FIELD' || kind === 'LITERAL') return true;
    return (
      columns.some((item) => ruleCanAggregate(target.entity, item.entity)) &&
      (kind === 'FIRST' || (kind === 'SUM' ? numeric.includes(type) : type === 'INTEGER'))
    );
  });
  const sources = expressionFields(columns, target, value.kind !== 'FIELD').filter(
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
          <Button type="link" size="small" onClick={() => editText(true)}>
            输入表达式
          </Button>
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
          <FieldSelector
            aria-label="来源字段"
            placeholder="选择来源字段"
            options={sources}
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
