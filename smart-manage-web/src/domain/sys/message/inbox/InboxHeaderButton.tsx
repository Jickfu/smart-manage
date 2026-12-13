import { useEffect, useState } from 'react';
import { Badge, Button } from 'antd';
import MessageOutlined from '@ant-design/icons/MessageOutlined';
import { useQuery } from '@tanstack/react-query';
import { inboxApi } from './api';
import { inboxQueryKeys } from './queryKeys';
import InboxPreviewDrawer from './InboxPreviewDrawer';
import { getBlockingQueryError, isResourceUnavailable } from '@/api/queryErrorFeedback';
import { inboxPollingInterval } from './inboxPresentation';

export default function InboxHeaderButton() {
  const [open, setOpen] = useState(false);
  const unreadQuery = useQuery({
    queryKey: inboxQueryKeys.unread(),
    queryFn: inboxApi.unreadSummary,
    // 仅关闭轮询后在重新聚焦时读取新间隔，明确拒绝时继续暂停。
    refetchOnWindowFocus: (query) =>
      query.state.data?.pollingIntervalSeconds === 0 && !isResourceUnavailable(query.state.error),
    refetchInterval: (query) =>
      isResourceUnavailable(query.state.error)
        ? false
        : inboxPollingInterval(query.state.data?.pollingIntervalSeconds),
    refetchIntervalInBackground: false,
  });
  const summary = getBlockingQueryError(unreadQuery) ? undefined : unreadQuery.data;
  const { refetch } = unreadQuery;
  useEffect(() => {
    if (summary?.pollingIntervalSeconds !== 0) return;
    // 在两个都可见的窗口之间切换不会触发 visibilitychange，与正在进行的摘要请求合并。
    const onFocus = () => {
      void refetch({ cancelRefetch: false });
    };
    window.addEventListener('focus', onFocus);
    return () => window.removeEventListener('focus', onFocus);
  }, [summary?.pollingIntervalSeconds, refetch]);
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
            if (!open) void unreadQuery.refetch();
            setOpen(!open);
          }}
        />
      </Badge>
      <InboxPreviewDrawer open={open} onClose={() => setOpen(false)} />
    </>
  );
}
