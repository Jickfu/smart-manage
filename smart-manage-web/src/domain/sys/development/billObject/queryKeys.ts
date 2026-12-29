export const billObjectKeys = {
  all: ['sys', 'development', 'billObject'] as const,
  lists: () => [...billObjectKeys.all, 'list'] as const,
  // 其他管理员发布后，刷新列表发现新版本时不能继续复用旧字段结构。
  detail: (objectKey: string, version: number) =>
    [...billObjectKeys.all, 'detail', objectKey, version] as const,
};
