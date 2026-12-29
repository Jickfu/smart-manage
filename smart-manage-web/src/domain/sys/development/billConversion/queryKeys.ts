const root = ['sys', 'development', 'billConversion'] as const;

export const billConversionKeys = {
  all: root,
  lists: () => [...root, 'list'] as const,
  detail: (id: string) => [...root, 'detail', id] as const,
  catalog: () => [...root, 'catalog'] as const,
};
