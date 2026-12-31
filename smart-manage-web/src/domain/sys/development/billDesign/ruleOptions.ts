import { parseExpression, type ExpressionNode } from '../formula/expression';
import { scalarLabel, type FormulaSignature } from '../formula/types';
import type { RuleValue as Expression } from '../billRuntime/businessRules';
import { referenceProperties, isMultiple } from '../billRuntime/billValues';
import type { BillEntity, BillField } from '../billRuntime/types';

export function ruleColumns(entities: BillEntity[]) {
  return entities.flatMap((entity) =>
    entity.fields.map((field) => ({
      field,
      entity,
      value: field.id,
      label: entity.name + ' / ' + field.name + ' · ' + field.key,
    })),
  );
}
export type RuleColumn = ReturnType<typeof ruleColumns>[number];
export function sourceFields(columns: RuleColumn[]) {
  return columns.flatMap(({ field, label, value }) => [
    { fieldId: value, property: undefined as string | undefined, field, value, label },
    ...(isMultiple(field) ? [] : referenceProperties(field)).map((item) => ({
      fieldId: value,
      property: item.id,
      value: value + '/' + item.id,
      label: label + ' / ' + item.name,
      field: {
        id: value,
        key: field.key,
        name: item.name,
        type: (item.type === 'ENUM' ? 'TEXT' : item.type) as BillField['type'],
      },
    })),
  ]);
}
export function ruleValueIssue(value?: Expression | null, depth = 0): string | undefined {
  if (!value || depth > 6) return '请设置取值，函数最多嵌套六层';
  if (value.kind === 'FUNCTION') {
    if (!value.key || !value.arguments) return '请选择函数并设置参数';
    for (const item of value.arguments) {
      const issue = ruleValueIssue(item, depth + 1);
      if (issue) return issue;
    }
  } else if (value.kind !== 'LITERAL' && !value.fieldId) return '请选择来源字段';
}

/** 键盘只是一种输入方式，最终仍保存字段稳定标识和已发布函数快照。 */
export function bindRuleExpression(
  text: string,
  columns: RuleColumn[],
  target: RuleColumn,
  functions: FormulaSignature[],
) {
  const parsed = parseExpression(text);
  if (!parsed.root) return { error: parsed.error };
  const sources = sourceFields(columns);
  const aliases = new Map(
    sources.map((item) => {
      const owner = columns.find((column) => column.value === item.fieldId)!.entity;
      return [
        owner.key + '.' + item.field.key + (item.property ? '.' + item.property : ''),
        item,
      ] as const;
    }),
  );
  function bind(node: ExpressionNode, expected: string, depth: number): Expression {
    const { token, args } = node;
    const problem = (reason: string) => new Error('第 ' + node.position + ' 个字符，' + reason);
    if (depth > 6) throw problem('函数最多嵌套六层');
    if (args) {
      const aggregate =
        token === 'sum'
          ? 'SUM'
          : token === 'count'
            ? 'COUNT'
            : token === 'first'
              ? 'FIRST'
              : undefined;
      if (aggregate) {
        const source = columns.find(
          (item) => item.entity.key + '.' + item.field.key === args[0]?.token,
        );
        if (
          args.length !== 1 ||
          args[0]?.args ||
          !source ||
          source.entity.key === 'head' ||
          target.entity.key !== 'head'
        )
          throw problem('汇总需要一个明细字段，且目标须为单头');
        if (
          (aggregate === 'COUNT' ? 'INTEGER' : source.field.type) !== expected ||
          (aggregate === 'SUM' && !['INTEGER', 'DECIMAL'].includes(expected))
        )
          throw problem('汇总类型不匹配');
        return { kind: aggregate, fieldId: source.value };
      }
      const fn = functions.find((item) => item.key === token);
      if (!fn || fn.returnType !== expected)
        throw problem('函数不可用或返回类型不是' + scalarLabel(expected));
      if (fn.parameters.length !== args.length)
        throw problem('函数需要 ' + fn.parameters.length + ' 个参数');
      return {
        kind: 'FUNCTION',
        key: fn.key,
        formula: fn.formula,
        arguments: args.map((item, index) => bind(item, fn.parameters[index]!.type, depth + 1)),
      };
    }
    if (token === 'null') return { kind: 'LITERAL', literal: null };
    if (
      token.startsWith("'") &&
      (expected === 'TEXT' || expected === 'DATE' || expected === 'DATETIME')
    )
      return { kind: 'LITERAL', literal: token.slice(1, -1) };
    if ((token === 'true' || token === 'false') && expected === 'BOOLEAN')
      return { kind: 'LITERAL', literal: token === 'true' };
    if (
      (expected === 'DECIMAL' && /^-?\d+(\.\d+)?$/.test(token)) ||
      (expected === 'INTEGER' && /^-?\d+$/.test(token))
    )
      return { kind: 'LITERAL', literal: token };
    const field = aliases.get(token);
    const owner = columns.find((item) => item.value === field?.fieldId)?.entity;
    if (!field || !owner || field.fieldId === target.field.id || field.field.type !== expected)
      throw problem('请填写有效的' + scalarLabel(expected) + '字段或固定值');
    if (owner.key !== 'head' && target.entity.id !== owner.id)
      throw problem('只能直接读取单头和当前行');
    return { kind: 'FIELD', fieldId: field.fieldId, property: field.property };
  }
  try {
    return { value: bind(parsed.root, target.field.type, 0) };
  } catch (error) {
    return { error: error instanceof Error ? error.message : '表达式无效' };
  }
}
