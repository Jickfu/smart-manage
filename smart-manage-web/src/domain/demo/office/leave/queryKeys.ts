const root = ['demo', 'leave'] as const;

export const leaveQueryKeys = {
  all: root,
  lists: () => [...root, 'list'] as const,
  detail: (id?: string) => [...root, id] as const,
};
