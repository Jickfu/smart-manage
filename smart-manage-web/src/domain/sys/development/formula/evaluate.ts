import { parseExpression, type ExpressionNode } from './expression';
import { decimalOperation } from './decimal';
import type { FormulaDefinition, Scalar } from './types';

type Preview = Scalar | undefined;
function dateValue(value: unknown) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value) || value.startsWith('0000'))
    return NaN;
  const time = Date.parse(value);
  return Number.isFinite(time) && new Date(time).toISOString().startsWith(value) ? time : NaN;
}

function builtin(key: string, args: unknown[]): Preview {
  const [left, right] = args;
  switch (key) {
    case 'concat.v1':
      return typeof left === 'string' &&
        typeof right === 'string' &&
        left.length + right.length <= 65536
        ? left + right
        : undefined;
    case 'daysBetween.v1': {
      const days = (dateValue(right) - dateValue(left)) / 86400000;
      return days >= 0 ? String(days) : undefined;
    }
    default: {
      const result = decimalOperation(key, args);
      return typeof result === 'string' && result.length > 128 ? undefined : result;
    }
  }
}

/** 仅预览已发布的纯表达式。null 表示空值传播，undefined 表示输入不完整或需要服务端计算。 */
export function evaluateFormula(
  key: string,
  formula: FormulaDefinition | null | undefined,
  args: readonly unknown[],
): Preview {
  let budget = 128;
  function invoke(
    name: string,
    definition: FormulaDefinition | null | undefined,
    inputs: readonly unknown[],
    depth: number,
  ): Preview {
    if (inputs.includes(undefined)) return undefined;
    if (inputs.includes(null)) return null;
    if (!definition) return builtin(name, [...inputs]);
    if (
      depth > 8 ||
      name !== definition.key ||
      definition.expression.length > 1024 ||
      definition.parameters.length !== inputs.length
    )
      return undefined;
    const { root } = parseExpression(definition.expression);
    if (!root) return undefined;
    const current = definition;
    function resolve(node: ExpressionNode, level: number): Preview {
      if (level > 8 || --budget < 0) return undefined;
      const item = node.token;
      if (node.args) {
        const values = node.args.map((child) => resolve(child, level + 1));
        return invoke(
          item,
          current.dependencies.find((dep) => dep.key === item),
          values,
          level + 1,
        );
      }
      if (item.startsWith("'")) return item.slice(1, -1);
      if (/^-?\d/.test(item)) return item;
      if (item === 'true' || item === 'false') return item === 'true';
      const input = inputs[current.parameters.findIndex((param) => param.key === item)];
      return typeof input === 'string' || typeof input === 'boolean' ? input : undefined;
    }
    return resolve(root, depth);
  }
  return invoke(key, formula, args, 1);
}
