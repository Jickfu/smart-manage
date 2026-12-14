import type { AlertIncidentFilters } from './types';

export const monitorAlertQueryKeys = {
  all: ['sys-monitor-alert'] as const,
  rules: () => ['sys-monitor-alert', 'rules'] as const,
  incidents: (filters: AlertIncidentFilters) =>
    ['sys-monitor-alert', 'incidents', filters] as const,
};
