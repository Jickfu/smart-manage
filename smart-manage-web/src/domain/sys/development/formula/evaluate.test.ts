import { describe, expect, it } from 'vitest';
import { evaluateFormula } from './evaluate';
import { isFormulaDefinition, type FormulaDefinition } from './types';

function formula(
  key: string,
  expression: string,
  dependencies: FormulaDefinition[] = [],
): FormulaDefinition {
  return {
    key,
    digest: 'a'.repeat(64),
    name: '费用',
    parameters: [{ name: '金额', key: 'amount', type: 'DECIMAL' }],
    expression,
    returnType: 'DECIMAL',
    dependencies,
  };
}
describe('设计预览的纯函数语义', () => {
  it('拒绝参数损坏、类型未知和依赖过深的导入快照', () => {
    const base = formula('custom.amount.v1', 'amount');
    expect(isFormulaDefinition(base)).toBe(true);
    expect(isFormulaDefinition({ ...base, parameters: [null] })).toBe(false);
    expect(isFormulaDefinition({ ...base, returnType: 'OBJECT' })).toBe(false);
    const bad = { ...base, dependencies: [base] };
    bad.dependencies[0] = bad;
    expect(isFormulaDefinition(bad)).toBe(false);
  });
  it('金额不损失整数位，小数保留精度并按指定精度向远离零的方向处理半数', () => {
    expect(evaluateFormula('add.v1', undefined, ['9007199254740992.00', '0.01'])).toBe(
      '9007199254740992.01',
    );
    expect(evaluateFormula('subtract.v1', undefined, ['5.00', '-3'])).toBe('8.00');
    expect(evaluateFormula('multiply.v1', undefined, ['1.20', '.'])).toBeUndefined();
    expect(evaluateFormula('multiplyRound.v1', undefined, ['-1.005', '1', '2'])).toBe('-1.01');
    expect(evaluateFormula('multiplyRound.v1', undefined, ['2.01', '1.5', '2'])).toBe('3.02');
    expect(evaluateFormula('multiplyRound.v1', undefined, ['2', '3', '19'])).toBeUndefined();
    expect(evaluateFormula('exceeds.v1', undefined, ['100.00', '100'])).toBe(false);
  });
  it('同日、非法日期、空值和不支持的部署函数分别处理', () => {
    expect(evaluateFormula('daysBetween.v1', undefined, ['2024-02-29', '2024-02-29'])).toBe('0');
    expect(
      evaluateFormula('daysBetween.v1', undefined, ['2023-02-29', '2023-03-01']),
    ).toBeUndefined();
    expect(
      evaluateFormula('daysBetween.v1', undefined, ['2024-02-29', '2024-02-28']),
    ).toBeUndefined();
    expect(evaluateFormula('concat.v1', undefined, ['前段', null])).toBeNull();
    expect(evaluateFormula('custom.missing.v1', undefined, ['前段'])).toBeUndefined();
  });
  it('冻结的嵌套公式只消费显式参数，终止超限调用', () => {
    const discount = formula('custom.discount.v1', 'multiplyRound.v1(amount, 0.95, 2)');
    const total = formula('custom.total.v1', 'add.v1(custom.discount.v1(amount), 10)', [discount]);
    expect(evaluateFormula(total.key, total, ['100'])).toBe('105.00');
    expect(evaluateFormula(total.key, total, [null])).toBeNull();
    expect(evaluateFormula(total.key, { ...total, dependencies: [] }, ['100'])).toBeUndefined();
    expect(
      evaluateFormula(total.key, { ...total, expression: 'amount; alert(1)' }, ['100']),
    ).toBeUndefined();
    const nested = formula(total.key, 'add.v1('.repeat(8) + 'amount' + ',1)'.repeat(8));
    expect(evaluateFormula(total.key, nested, ['100'])).toBeUndefined();
  });
});
