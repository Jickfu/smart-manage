import { parseExpression, type ExpressionNode } from '../formula/expression';
import { scalarLabel, type FormulaSignature } from '../formula/types';
import type { RuleValue as Expression } from '../billRuntime/businessRules';
import { referenceProperties, isMultiple } from '../billRuntime/billValues';
import type { BillEntity, BillField } from '../billRuntime/types';

export function ruleCanRead(target: BillEntity, source: BillEntity) {
  return source.key === 'head' || source.id === target.id || target.parentEntryId === source.id;
}

export function ruleCanAggregate(target: BillEntity, source: BillEntity) {
  return source.key !== 'head' && (target.key === 'head' || source.parentEntryId === target.id);
}

export const comparisonNames = {
  EQ: '等于',
  NE: '不等于',
  GT: '大于',
  GE: '大于等于',
  LT: '小于',
  LE: '小于等于',
  EMPTY: '为空',
  NOT_EMPTY: '不为空',
};

export function emptyComparison(operator: string) {
  return operator === 'EMPTY' || operator === 'NOT_EMPTY';
}

export function ruleColumns(entities: BillEntity[]) {
  return entities.flatMap((entity) =>
    entity.fields.map((field) => ({
      field,
      entity,
      value: field.id,
      label: entity.name + ' / ' + field.name + ' · ' + field.key,
      path: entity.key + '.' + field.key,
    })),
  );
}
export type RuleColumn = ReturnType<typeof ruleColumns>[number];
export function sourceFields(columns: RuleColumn[]) {
  return columns.flatMap(({ field, label, value, path }) => [
    { fieldId: value, property: undefined as string | undefined, field, value, label, path },
    ...(isMultiple(field) ? [] : referenceProperties(field)).map((item) => ({
      fieldId: value,
      property: item.id,
      value: value + '/' + item.id,
      label: label + ' / ' + item.name,
      // 自定义属性的稳定标识允许连字符和数字开头，以字符串传入，保留原值并避免与运算符混淆。
      path: item.id.startsWith('field:')
        ? path + ".field('" + item.id.slice('field:'.length) + "')"
        : path + '.' + item.id,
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
  const aliases = new Map(sources.map((item) => [item.path, item]));
  function bind(node: ExpressionNode, expected: string, depth: number): Expression {
    const { token, args } = node;
    const problem = (reason: string) => new Error('第 ' + node.position + ' 个字符，' + reason);
    if (depth > 6) throw problem('函数最多嵌套六层');
    if (args && !token.endsWith('.field')) {
      const aggregate =
        token === 'sum'
          ? 'SUM'
          : token === 'count'
            ? 'COUNT'
            : token === 'first'
              ? 'FIRST'
              : undefined;
      if (aggregate) {
        const source = columns.find((item) => item.path === args[0]?.token);
        if (
          args.length !== 1 ||
          args[0]?.args ||
          !source ||
          !ruleCanAggregate(target.entity, source.entity)
        )
          throw problem('单头可汇总明细，父行仅可汇总所属子行');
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
    // field('标识') 只匹配当前对象已公开的属性，和普通字段共用下方类型、所有者及行范围校验。
    if (args && (args.length !== 1 || !args[0]?.token.startsWith("'")))
      throw problem('引用属性需要一个用单引号包围的标识');
    const field = aliases.get(args ? token + '(' + args[0]!.token + ')' : token);
    const owner = columns.find((item) => item.value === field?.fieldId)?.entity;
    if (!field || !owner || field.fieldId === target.field.id || field.field.type !== expected)
      throw problem('请填写有效的' + scalarLabel(expected) + '字段或固定值');
    if (!ruleCanRead(target.entity, owner)) throw problem('只能直接读取单头、父行和当前行');
    return { kind: 'FIELD', fieldId: field.fieldId, property: field.property };
  }
  try {
    return { value: bind(parsed.root, target.field.type, 0) };
  } catch (error) {
    return { error: error instanceof Error ? error.message : '表达式无效' };
  }
}
