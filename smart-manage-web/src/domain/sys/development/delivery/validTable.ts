/** 单据设计、模板与应用复制共用的物理表名约束，实际占用由发布预检核对。 */
export function validTable(domain: string | undefined, value: string) {
  return (
    !!domain &&
    value.length > domain.length + 3 &&
    value.startsWith('t_' + domain + '_') &&
    /^[a-z][a-z0-9_]{0,49}$/.test(value)
  );
}
