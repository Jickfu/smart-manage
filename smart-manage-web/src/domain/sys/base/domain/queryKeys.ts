export const domainQueryKeys = {
  all: ['sys', 'domain'] as const,
  lists: () => [...domainQueryKeys.all, 'list'] as const,
  enabledSelector: 'sys-enabled-domain',
  details: () => [...domainQueryKeys.all, 'detail'] as const,
  detail: (id: string | null) => [...domainQueryKeys.details(), id] as const,
};
