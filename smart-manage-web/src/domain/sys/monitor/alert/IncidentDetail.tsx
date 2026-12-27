import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Descriptions, Space, Spin, Table, Tag } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { OperationType } from '@/domain/common/page/types';
import { openApp } from '@/services/navigationService';
import { useWorkbenchStore } from '@/stores/workbench';
import { recordAccess } from '../../message/email/permissions';
import { emailStatusLabels } from '../../message/email/types';
import { useMonitorNavigation } from '../common/useMonitorNavigation';
import { monitorAlertApi } from './api';
import { monitorAlertQueryKeys as keys } from './queryKeys';
import { scopeLabels, severityColor, severityLabels, statusLabels } from './labels';
import type { AlertRule } from './types';

const notificationTypes: Record<string, string> = {
  FIRING: '触发',
  REPEAT: '重复',
  RECOVERY: '恢复',
};
const outboxStatus: Record<string, string> = {
  PENDING: '等待入队',
  PROCESSING: '入队中',
  SUCCESS: '已入队',
  RETRY: '等待重试',
  FAILED: '入队失败',
  SKIPPED: '已跳过',
};
const closeLabels: Record<string, string> = {
  PENDING_CLEARED: '触发条件消失',
  INSTANCE_RETIRED: '实例退役',
  RULE_DISABLED: '规则停用',
  METRIC_UNAVAILABLE: '指标不可用',
};
const pageSize = 5;
interface Props {
  id: string;
  appNumber: string;
  rules: AlertRule[];
  onClose: () => void;
}

export default function IncidentDetail({ id, appNumber, rules, onClose }: Props) {
  const [page, setPage] = useState(1);
  const feedback = useOperationFeedback();
  const mail = usePermissionAccess(recordAccess.prefix);
  const navigate = useMonitorNavigation(appNumber);
  const openRuntime = navigate('runtime_monitor', 'sys/monitor/runtime');
  // 首页可能展示的事件已恢复，按事件 ID 独立重读，不能沿用活动状态过滤。
  const detail = useQuery({
    queryKey: keys.detail(id),
    queryFn: () => monitorAlertApi.incidents({ incidentId: id, pageNum: 1, pageSize: 1 }),
    meta: { errorPresentation: 'local-initial' },
    gcTime: 0,
  });
  const detailError = getBlockingQueryError(detail);
  const event = detailError ? undefined : detail.data?.records[0];
  const rule = rules.find((item) => item.ruleCode === event?.ruleCode);
  const notices = useQuery({
    queryKey: keys.notifications(id, page),
    queryFn: () => monitorAlertApi.notifications(id, page, pageSize),
    enabled: Boolean(event),
    meta: { errorPresentation: 'local-initial' },
    gcTime: 0,
  });
  const noticeError = getBlockingQueryError(notices);
  const openMessage = async (taskId: string) => {
    const result = await openApp('message');
    if (result.status === 'failed') {
      feedback.fromError(result.error, '消息服务打开失败');
      return;
    }
    if (result.status !== 'activated' && result.status !== 'opened') return;
    useWorkbenchStore
      .getState()
      .openBillTab('message', 'sys/message/email-record/detail', taskId, OperationType.VIEW);
  };
  const openTarget = () => {
    if (!event || !openRuntime || event.scopeType === 'DATABASE') return;
    if (
      openRuntime(
        event.scopeType === 'INSTANCE' ? { instanceId: event.scopeId } : { hostId: event.scopeId },
      )
    )
      onClose();
  };
  return (
    <AppModal
      open
      title="告警事件详情"
      width="min(920px, calc(100vw - 16px))"
      onCancel={onClose}
      footer={
        <>
          {event && event.scopeType !== 'DATABASE' && openRuntime && (
            <Button onClick={openTarget}>定位运行监控</Button>
          )}
          <Button onClick={onClose}>关闭</Button>
        </>
      }
    >
      <div className="sm-monitor-incident-detail">
        {detailError ? (
          <RequestErrorState error={detailError} onRetry={() => void detail.refetch()} />
        ) : detail.isLoading ? (
          <Spin />
        ) : !event ? (
          <Alert type="info" showIcon title="该告警事件已不存在" />
        ) : (
          <>
            <Descriptions
              size="small"
              column={{ xs: 1, sm: 2 }}
              items={[
                { key: 'rule', label: '规则', children: event.ruleName },
                {
                  key: 'status',
                  label: '状态',
                  children: (
                    <Space>
                      <Tag color={severityColor[event.severity]}>
                        {severityLabels[event.severity]}
                      </Tag>
                      {statusLabels[event.status]}
                      {event.closeReason && (closeLabels[event.closeReason] ?? event.closeReason)}
                    </Space>
                  ),
                },
                {
                  key: 'scope',
                  label: '对象',
                  children: `${scopeLabels[event.scopeType]} / ${event.scopeId}`,
                },
                {
                  key: 'value',
                  label: '最新 / 峰值',
                  children: `${event.lastValueDisplay} / ${event.peakValueDisplay}`,
                },
                { key: 'start', label: '开始时间', children: event.startedAt },
                { key: 'fired', label: '触发时间', children: event.firedAt ?? '—' },
                { key: 'recovered', label: '恢复时间', children: event.recoveredAt ?? '—' },
                {
                  key: 'mail',
                  label: '当前邮件通知',
                  children: rule ? (rule.emailEnabled ? '已开启' : '已关闭') : '—',
                },
                { key: 'summary', label: '摘要', span: 'filled', children: event.summary },
              ]}
            />
            <strong>邮件通知</strong>
            {noticeError ? (
              <RequestErrorState error={noticeError} onRetry={() => void notices.refetch()} />
            ) : (
              <Table
                size="small"
                loading={notices.isFetching}
                rowKey="id"
                scroll={{ x: 800 }}
                dataSource={notices.data?.records ?? []}
                pagination={{
                  size: 'small',
                  pageSize,
                  current: page,
                  onChange: setPage,
                  showSizeChanger: false,
                  total: notices.data?.total ?? 0,
                  hideOnSinglePage: true,
                }}
                locale={{ emptyText: '该事件尚无邮件通知记录' }}
                columns={[
                  { title: '创建时间', dataIndex: 'createTime', width: 158, ellipsis: true },
                  {
                    title: '类型',
                    dataIndex: 'notificationType',
                    width: 66,
                    ellipsis: true,
                    render: (type: string) => notificationTypes[type] ?? type,
                  },
                  {
                    title: '入队状态',
                    dataIndex: 'status',
                    width: 95,
                    ellipsis: true,
                    render: (status: string) => outboxStatus[status] ?? status,
                  },
                  { title: '尝试次数', dataIndex: 'attemptCount', width: 82, ellipsis: true },
                  {
                    title: '投递结果',
                    ellipsis: true,
                    width: 123,
                    render: (_, row) =>
                      row.emailTaskId && mail.can(recordAccess.permissions.detail) ? (
                        <Button
                          type="link"
                          size="small"
                          onClick={() => void openMessage(row.emailTaskId!)}
                        >
                          {emailStatusLabels[row.deliveryStatus ?? ''] ?? '发送详情'}
                        </Button>
                      ) : (
                        '—'
                      ),
                  },
                  // 失败原因、通知编号与重试时间需同时可读。
                  {
                    title: '说明',
                    ellipsis: false,
                    render: (_, row) =>
                      row.reason ? (
                        <>
                          {row.reason}
                          <div>通知 ID {row.id}</div>
                          {row.nextAttemptTime && <div>下次重试 {row.nextAttemptTime}</div>}
                        </>
                      ) : (
                        '—'
                      ),
                  },
                ]}
              />
            )}
          </>
        )}
      </div>
    </AppModal>
  );
}
