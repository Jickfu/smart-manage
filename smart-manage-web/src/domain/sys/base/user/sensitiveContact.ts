interface SensitiveContactUpdateOptions {
  isAddNew: boolean;
  canReadSensitive: boolean;
  changed: boolean;
}

/** 未获明文权限且未主动重新填写时不提交字段，避免把遮罩值写回数据库。 */
export function resolveSensitiveContactUpdate(
  value: unknown,
  options: SensitiveContactUpdateOptions,
): string | undefined {
  if (!options.isAddNew && !options.canReadSensitive && !options.changed) return undefined;
  const contact = String(value ?? '').trim();
  // 编辑明文时空串表示清除。仅解锁遮罩但未填新值时，不能误删原联系方式。
  if (!options.isAddNew && options.canReadSensitive) return contact;
  return contact || undefined;
}
