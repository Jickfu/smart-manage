interface SensitiveContactUpdateOptions {
  isAddNew: boolean;
  canReadSensitive: boolean;
  changed: boolean;
}

/** 编辑时只提交主动修改的联系方式，避免覆盖未改动字段。 */
export function resolveSensitiveContactUpdate(
  value: unknown,
  options: SensitiveContactUpdateOptions,
): string | undefined {
  if (!options.isAddNew && !options.changed) return undefined;
  const contact = String(value ?? '').trim();
  // 编辑明文时空串表示清除。仅解锁遮罩但未填新值时，不能误删原联系方式。
  if (!options.isAddNew && options.canReadSensitive) return contact;
  return contact || undefined;
}
