export const billDesignKeys = {
  all: ['sys', 'billDesign'] as const,
  list: () => [...billDesignKeys.all, 'list'] as const,
  catalog: () => [...billDesignKeys.all, 'catalog'] as const,
  detail: (objectKey: string) => [...billDesignKeys.all, 'detail', objectKey] as const,
  fieldAccess: (objectKey: string) => [...billDesignKeys.all, 'fieldAccess', objectKey] as const,
};
