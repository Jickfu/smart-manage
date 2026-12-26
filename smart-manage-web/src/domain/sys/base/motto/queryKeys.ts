export const mottoQueryKeys = {
  all: ['sys', 'motto'] as const,
  current: (open: boolean) => [...mottoQueryKeys.all, 'current', open] as const,
  lists: () => [...mottoQueryKeys.all, 'list'] as const,
  detail: (id?: string) => [...mottoQueryKeys.all, 'detail', id] as const,
};
