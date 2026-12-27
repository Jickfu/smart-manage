import { useEffect, useState } from 'react';
import { Badge, Button } from 'antd';
import MessageOutlined from '@ant-design/icons/MessageOutlined';
import { useQuery } from '@tanstack/react-query';
import { ApiError } from '@/api/ApiError';
import { isErrorFeedbackSuppressed } from '@/api/errorPresentation';
import { inboxApi } from './api';
import { inboxQueryKeys } from './queryKeys';
import InboxPreviewDrawer from './InboxPreviewDrawer';
import { getBlockingQueryError, isResourceUnavailable } from '@/api/queryErrorFeedback';
import { inboxPollingInterval } from './inboxPresentation';
import type { InboxUnreadSummary } from './types';

// 首次读取即使 HTTP 200，也要根据 Result 业务码识别系统、持久化、外部服务故障或查询超时。
const transientSummaryCodes = new Set([100500, 100503, 100504, 100505]);

function pauseSummaryRecovery(error: unknown) {
  return (
    isResourceUnavailable(error) ||
    isErrorFeedbackSuppressed(error) ||
    (error instanceof ApiError && error.source === 'API' && error.apiCode === 100502)
  );
}

// 首次请求失败时尚未获得服务端间隔。只恢复临时故障，配置错误和明确拒绝仍等手动重试。
function temporaryFailure(error: unknown) {
  return (
    error instanceof ApiError &&
    (error.source === 'NETWORK' ||
      error.source === 'TIMEOUT' ||
      (error.source === 'API' &&
        error.apiCode !== undefined &&
        transientSummaryCodes.has(error.apiCode)) ||
      (error.source === 'HTTP' && (error.httpStatus ?? 0) >= 500))
  );
}

function shouldRefreshOnFocus(data: InboxUnreadSummary | undefined, error: unknown) {
  if (pauseSummaryRecovery(error)) return false;
  return data ? data.pollingIntervalSeconds === 0 : temporaryFailure(error);
}

export default function InboxHeaderButton() {
  const [open, setOpen] = useState(false);
  const unreadQuery = useQuery({
    queryKey: inboxQueryKeys.unread(),
    queryFn: inboxApi.unreadSummary,
    refetchOnWindowFocus: ({ state }) => shouldRefreshOnFocus(state.data, state.error),
    refetchInterval: ({ state }) => {
      if (pauseSummaryRecovery(state.error)) return false;
      if (!state.data && temporaryFailure(state.error)) {
        return Math.min(300_000, 30_000 * 2 ** (state.errorUpdateCount - 1));
      }
      return inboxPollingInterval(state.data?.pollingIntervalSeconds);
    },
    refetchIntervalInBackground: false,
  });
  const summary = getBlockingQueryError(unreadQuery) ? undefined : unreadQuery.data;
  const { refetch } = unreadQuery;
  const refreshOnFocus = shouldRefreshOnFocus(unreadQuery.data, unreadQuery.error);
  useEffect(() => {
    if (!refreshOnFocus) return;
    // 在两个都可见的窗口之间切换不会触发 visibilitychange，与正在进行的摘要请求合并。
    const onFocus = () => {
      if (!document.hidden) void refetch({ cancelRefetch: false });
    };
    window.addEventListener('focus', onFocus);
    return () => window.removeEventListener('focus', onFocus);
  }, [refreshOnFocus, refetch]);
  return (
    <>
      <Badge count={summary?.overflow ? '99+' : summary?.unreadCount} size="small" offset={[-4, 4]}>
        <Button
          className="sm-header-action-button"
          type="text"
          icon={<MessageOutlined />}
          aria-label="消息通知"
          aria-expanded={open}
          onClick={() => {
            if (!open) void unreadQuery.refetch({ cancelRefetch: false });
            setOpen(!open);
          }}
        />
      </Badge>
      <InboxPreviewDrawer open={open} onClose={() => setOpen(false)} />
    </>
  );
}
