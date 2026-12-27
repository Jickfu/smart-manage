import { useEffect, useRef, useState } from 'react';
import { DomainView } from '@/domain/common/registry/DomainView';
import { Button, Tag } from 'antd';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { EditPageShell } from '@/domain/common/page/EditPageShell';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { inboxApi } from './api';
import { inboxQueryKeys } from './queryKeys';
import { refreshInboxAfterRead } from './refreshInboxAfterRead';
import { formatInboxTime, inboxLevelLabels, inboxReceiptId } from './inboxPresentation';
import type { InboxReceiptKey } from './types';

export default function InboxDetailView({
  receipt,
  active,
  onBack,
  tabKey,
  onTitleChange,
  onDirtyChange,
}: {
  receipt: InboxReceiptKey;
  active: boolean;
  onBack: () => void;
  tabKey?: string;
  onTitleChange?: (key: string, title: string) => void;
  onDirtyChange?: (dirty: boolean) => void;
}) {
  const queryClient = useQueryClient();
  // 只保留已打开的导航目标。业务页自行鉴权，消息刷新或过期不能卸载有未提交内容的业务页。
  const [business, setBusiness] = useState<{
    viewKey: string;
    resourceId: string;
    actionPayload: string;
  }>();
  const autoReadKey = useRef<string | undefined>(undefined);
  const detailQuery = useQuery({
    queryKey: inboxQueryKeys.detail(receipt.messageId, receipt.receivedTime),
    queryFn: () => inboxApi.detail(receipt),
    enabled: active && !business,
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(detailQuery);
  const detail = error ? undefined : detailQuery.data;
  const target =
    detail?.resourceType && detail.resourceId && detail.actionCode
      ? {
          viewKey: `message:${detail.resourceType}:${detail.actionCode}`,
          resourceId: detail.resourceId,
          actionPayload: detail.actionPayload ?? '',
        }
      : undefined;
  useEffect(() => {
    if (tabKey && (detail || error)) onTitleChange?.(tabKey, detail?.title ?? '消息详情');
  }, [tabKey, detail, error, onTitleChange]);
  const { mutate: markRead, isPending } = useCommandMutation({
    mutationFn: (read: boolean) =>
      read ? inboxApi.markRead([receipt]) : inboxApi.markUnread([receipt]),
    onSuccess: (_, read) => refreshInboxAfterRead(queryClient, read ? [receipt] : undefined),
  });
  useEffect(() => {
    // 只有成功读取自己的详情后才标记；严格模式重放和缓存刷新不重复自动执行。
    const key = inboxReceiptId(receipt);
    if (
      active &&
      !business &&
      detailQuery.isSuccess &&
      !detailQuery.isFetching &&
      detail &&
      !error &&
      autoReadKey.current !== key
    ) {
      // 首次打开已读消息也要记住收件键，避免刷新时撤销用户主动标记的未读。
      autoReadKey.current = key;
      if (!detail.readStatus) markRead(true);
    }
  }, [
    active,
    business,
    detailQuery.isSuccess,
    detailQuery.isFetching,
    detail,
    error,
    markRead,
    receipt,
  ]);
  if (business)
    return (
      <DomainView
        viewKey={business.viewKey}
        resourceId={business.resourceId}
        context={{ actionPayload: business.actionPayload }}
        active={active}
        onDirtyChange={onDirtyChange}
        onBack={() => {
          onDirtyChange?.(false);
          setBusiness(undefined);
        }}
      />
    );
  return (
    <div className="sm-inbox-detail-page">
      <EditPageShell
        title={detail?.title ?? '消息详情'}
        loading={detailQuery.isLoading}
        error={error}
        onRetry={() => {
          if (active) void detailQuery.refetch();
        }}
        actions={
          <>
            <Button type="primary" onClick={onBack}>
              返回列表
            </Button>
            {target && (
              <Button type="primary" onClick={() => setBusiness(target)}>
                查看业务
              </Button>
            )}
            <Button
              type="primary"
              disabled={!detail || Boolean(error)}
              loading={isPending}
              onClick={() => {
                if (active && detail && !error) {
                  autoReadKey.current = inboxReceiptId(receipt);
                  markRead(!detail.readStatus);
                }
              }}
            >
              {detail?.readStatus ? '标记未读' : '标记已读'}
            </Button>
          </>
        }
      >
        {detail && (
          <article className="sm-inbox-detail">
            <h2>{detail.title}</h2>
            <div className="sm-inbox-detail-meta">
              <Tag
                color={
                  detail.level === 'URGENT'
                    ? 'error'
                    : detail.level === 'IMPORTANT'
                      ? 'warning'
                      : 'default'
                }
              >
                {inboxLevelLabels[detail.level]}
              </Tag>
              <span>{detail.senderName ?? '系统通知'}</span>
              <time>{formatInboxTime(detail.receivedTime)}</time>
            </div>
            <div className="sm-inbox-detail-content">{detail.content}</div>
          </article>
        )}
      </EditPageShell>
    </div>
  );
}
