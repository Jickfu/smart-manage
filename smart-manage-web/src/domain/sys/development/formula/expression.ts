export interface ExpressionNode {
  token: string;
  position: number;
  args?: ExpressionNode[];
}
type ParseResult =
  | { root: ExpressionNode; error?: undefined }
  | { root?: undefined; error: string };

/** 键盘录入和本地预览使用同一受限语法。标识符由调用方按参数或字段解释，原文不会作为脚本执行。 */
export function parseExpression(text: string): ParseResult {
  if (text.length > 1024) return { error: '表达式不能超过 1024 个字符' };
  let offset = 0;
  let remaining = 128;
  const token = /[A-Za-z][A-Za-z0-9_.]*|-?\d+(?:\.\d+)?|'[^'\r\n]*'/y;
  function peek() {
    while (offset < text.length && /\s/.test(text.charAt(offset))) offset++;
    return text.charAt(offset);
  }
  function parse(depth: number): ExpressionNode | undefined {
    if (depth > 8 || --remaining < 0) return;
    peek();
    const position = offset + 1;
    token.lastIndex = offset;
    const item = token.exec(text)?.[0];
    if (!item) return;
    offset = token.lastIndex;
    if (peek() !== '(') return { token: item, position };
    if (!/^[A-Za-z]/.test(item)) return;
    offset++;
    const args: ExpressionNode[] = [];
    while (true) {
      const argument = parse(depth + 1);
      if (!argument) return;
      args.push(argument);
      if (peek() !== ',') break;
      offset++;
    }
    if (peek() !== ')') return;
    offset++;
    return { token: item, position, args };
  }
  const root = parse(1);
  if (!root || peek())
    return { error: '第 ' + (offset + 1) + ' 个字符附近的名称、参数或括号无效，或表达式超出限制' };
  return { root };
}
export function directFunctionKeys(expression: string): string[] {
  const keys = new Set<string>();
  function collect(node: ExpressionNode) {
    if (!node.args) return;
    keys.add(node.token);
    node.args.forEach(collect);
  }
  const { root } = parseExpression(expression);
  if (root) collect(root);
  return [...keys];
}
