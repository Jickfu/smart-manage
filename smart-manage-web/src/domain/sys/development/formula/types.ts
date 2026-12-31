export const scalarTypes = {
  TEXT: '文本',
  INTEGER: '整数',
  DECIMAL: '小数',
  BOOLEAN: '布尔',
  DATE: '日期',
  DATETIME: '日期时间',
};
export function scalarLabel(type: string) {
  return scalarTypes[type as keyof typeof scalarTypes] ?? type;
}
export const typeOptions = Object.entries(scalarTypes).map(([value, label]) => ({ value, label }));
export interface FormulaParameter {
  key: string;
  name: string;
  type: string;
}
interface FormulaHeader {
  key: string;
  name: string;
  description?: string | null;
  parameters: FormulaParameter[];
  returnType: string;
}
export interface FormulaDefinition extends FormulaHeader {
  digest: string;
  expression: string;
  dependencies: FormulaDefinition[];
}

/** 导入时仅确认结构可安全渲染，签名、摘要、调用和依赖的有效性由服务端统一核验。 */
export function isFormulaDefinition(value: unknown): value is FormulaDefinition {
  let remaining = 128;
  function visit(node: unknown, depth: number): boolean {
    if (depth > 8 || --remaining < 0 || !node || typeof node !== 'object' || Array.isArray(node))
      return false;
    const candidate = node as Partial<FormulaDefinition>;
    const parameters = candidate.parameters;
    return (
      typeof candidate.key === 'string' &&
      /^custom\.[a-z][a-z0-9_]{0,39}\.v[1-9]\d{0,8}$/.test(candidate.key) &&
      typeof candidate.name === 'string' &&
      !!candidate.name.trim() &&
      candidate.name.length <= 80 &&
      (candidate.description == null ||
        (typeof candidate.description === 'string' && candidate.description.length <= 500)) &&
      typeof candidate.returnType === 'string' &&
      Object.hasOwn(scalarTypes, candidate.returnType) &&
      typeof candidate.digest === 'string' &&
      /^[a-f0-9]{64}$/.test(candidate.digest) &&
      typeof candidate.expression === 'string' &&
      !!candidate.expression.trim() &&
      candidate.expression.length <= 1024 &&
      Array.isArray(parameters) &&
      parameters.length > 0 &&
      parameters.length <= 16 &&
      parameters.every(
        (parameter) =>
          !!parameter &&
          typeof parameter.key === 'string' &&
          /^[a-zA-Z][a-zA-Z0-9_]{0,39}$/.test(parameter.key) &&
          typeof parameter.name === 'string' &&
          !!parameter.name.trim() &&
          parameter.name.length <= 40 &&
          typeof parameter.type === 'string' &&
          Object.hasOwn(scalarTypes, parameter.type),
      ) &&
      Array.isArray(candidate.dependencies) &&
      candidate.dependencies.length <= 16 &&
      candidate.dependencies.every((item) => visit(item, depth + 1))
    );
  }
  return visit(value, 1);
}
export interface FormulaSignature extends FormulaHeader {
  group: string;
  kind: 'BUILTIN' | 'JAVA' | 'SCRIPT' | 'FORMULA';
  formula?: FormulaDefinition;
}
export type Scalar = string | boolean | null;
export interface FormulaExample {
  arguments: Scalar[];
  expected?: Scalar;
}
export interface FormulaDraft extends Omit<FormulaHeader, 'key'> {
  id?: string;
  version?: number;
  number: string;
  revision: number;
  expression: string;
  tests: FormulaExample[];
}
export interface FormulaVersion {
  id: string;
  version: number;
  number: string;
  revision: number;
  released: boolean;
  definition: FormulaDefinition;
  tests: FormulaExample[];
}
export interface FormulaResult {
  actual: Scalar;
  matches?: boolean | null;
}
export function versionSignature(formula: FormulaDefinition): FormulaSignature {
  const { key, name, description, parameters, returnType } = formula;
  return {
    key,
    name,
    description,
    parameters,
    returnType,
    formula,
    group: '在线公式',
    kind: 'FORMULA',
  };
}
