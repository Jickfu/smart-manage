export function createRefSelection<T extends Record<string, unknown>>(
  value: T | T[] | null | undefined,
  multiple: boolean,
  keyField: string,
): Map<string, T> {
  const selection = new Map<string, T>();
  if (value == null) return selection;
  if (multiple && Array.isArray(value)) {
    for (const record of value) selection.set(String(record[keyField]), record);
    return selection;
  }
  if (!multiple) {
    const record = value as T;
    selection.set(String(record[keyField]), record);
  }
  return selection;
}

export function mergeRefTableSelection<T extends Record<string, unknown>>(
  previous: Map<string, T>,
  nextKeys: React.Key[],
  currentPageRows: T[],
  keyField: string,
): Map<string, T> {
  const keys = new Set(nextKeys.map(String));
  const next = new Map(previous);
  for (const key of previous.keys()) {
    if (!keys.has(key)) next.delete(key);
  }
  for (const record of currentPageRows) {
    const key = String(record[keyField]);
    if (keys.has(key) && !next.has(key)) next.set(key, record);
  }
  return next;
}
