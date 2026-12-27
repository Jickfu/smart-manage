import request from '@/api/request';
import type { PageData, Result } from '@/types/api';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import type {
  AlertNotification,
  AlertIncident,
  AlertIncidentFilters,
  AlertRule,
  AlertRuleSave,
} from './types';
export const monitorAlertApi = {
  rules: () =>
    request
      .get<Result<AlertRule[]>>('/sys/monitor/alert/rules')
      .then((response) => response.data.data),
  saveRule: (data: AlertRuleSave) =>
    request
      .put<Result<void>>('/sys/monitor/alert/rules', data)
      .then((response) => response.data.data),
  notifications: (incidentId: string, pageNum: number, pageSize: number) =>
    request
      .get<
        Result<PageData<AlertNotification>>
      >('/sys/monitor/alert/notifications', { params: { incidentId, pageNum, pageSize } })
      .then((response) => response.data.data),
  incidents: (params: ListPageQueryParams & AlertIncidentFilters) =>
    request
      .get<Result<PageData<AlertIncident>>>('/sys/monitor/alert/incidents', { params })
      .then((response) => response.data.data),
};
