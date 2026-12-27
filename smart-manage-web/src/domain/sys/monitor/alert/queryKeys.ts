import type { AlertIncidentFilters } from './types';

export const monitorAlertQueryKeys = {
  all: ['sys-monitor-alert'] as const,
  rules: () => ['sys-monitor-alert', 'rules'] as const,
  detail: (id: string) => ['sys-monitor-alert', 'detail', id] as const,
  notifications: (id: string, page: number) =>
    ['sys-monitor-alert', 'notifications', id, page] as const,
  incidents: (filters: AlertIncidentFilters) =>
    ['sys-monitor-alert', 'incidents', filters] as const,
};
