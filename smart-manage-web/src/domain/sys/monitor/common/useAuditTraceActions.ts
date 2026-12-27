import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { loginLogAccess } from '../loginLog/permissions';
import { operateLogAccess } from '../operateLog/permissions';
import { useMonitorNavigation } from './useMonitorNavigation';

export function useAuditTraceActions(
  appNumber: string,
  target: 'login' | 'operate',
  detail?: { traceId?: string; createTime: string },
): PermissionAction[] {
  const feedback = useOperationFeedback();
  const navigate = useMonitorNavigation(appNumber);
  const access = target === 'login' ? loginLogAccess : operateLogAccess;
  const { can } = usePermissionAccess(access.prefix);
  if (!detail?.traceId) return [];
  const { traceId, createTime } = detail;
  const actions: PermissionAction[] = [
    {
      key: 'copy-trace',
      label: '复制 Trace ID',
      onClick: async () => {
        try {
          await navigator.clipboard.writeText(traceId);
          feedback.success('Trace ID 已复制');
        } catch {
          feedback.error('复制失败，请检查浏览器剪贴板权限');
        }
      },
    },
  ];
  const open =
    target === 'login'
      ? navigate('login_log', 'sys/monitor/login-log', 'LIST')
      : navigate('operation_log', 'sys/monitor/operate-log', 'LIST');
  if (open && can(access.permissions.list)) {
    actions.push({
      key: 'related-log',
      label: target === 'login' ? '关联登录日志' : '关联操作日志',
      onClick: () => open({ traceId, createTime }),
    });
  }
  return actions;
}
