import { useState } from 'react';
import { DomainView } from '@/domain/common/registry/DomainView';
import { ContentTabBoundary } from '@/domain/common/page/tab/ContentTabBoundary';
import { Button, Drawer, Empty, Spin, Tabs } from 'antd';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import InboxPreviewItem from '@/domain/common/component/InboxPreviewItem';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { openInboxCenter } from '@/services/navigationService';
import { inboxApi } from './api';
import { inboxQueryKeys } from './queryKeys';
import { inboxReceiptId, inboxReceiptKey } from './inboxPresentation';
import type { InboxReceiptKey } from './types';
import './InboxCenter.css';

export default function InboxPreviewDrawer({
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
}) {
  const [section, setSection] = useState<'messages' | 'tasks'>('messages');
  const previewQuery = useQuery({
    queryKey: inboxQueryKeys.preview(),
    queryFn: () => inboxApi.list({ pageSize: 10, unreadOnly: true, monthOnly: false }),
    enabled: open && section === 'messages',
    meta: { errorPresentation: 'local-initial' },
  });
  const error = getBlockingQueryError(previewQuery);
  const navigate = (receipt?: InboxReceiptKey) => {
    onClose();
    openInboxCenter(section, receipt);
  };
  return (
    <Drawer
      rootClassName="sm-inbox-preview"
      aria-label="消息与任务预览"
      classNames={{ body: 'sm-inbox-preview-body' }}
      placement="right"
      size="min(400px, 100vw)"
      open={open}
      mask={false}
      focusable={{ trap: false, focusTriggerAfterClose: false }}
      getContainer={false}
      closable={false}
      onClose={onClose}
    >
      <Tabs
        className="sm-inbox-preview-top"
        classNames={{ header: 'sm-inbox-preview-tabs', item: 'sm-inbox-preview-tab' }}
        activeKey={section}
        items={[
          { key: 'tasks', label: '任务' },
          { key: 'messages', label: '消息' },
        ]}
        onChange={(key) => setSection(key as 'messages' | 'tasks')}
        tabBarExtraContent={
          <Button type="link" className="sm-inbox-preview-more" onClick={() => navigate()}>
            更多
          </Button>
        }
      />
      <div className="sm-inbox-preview-content">
        {section === 'tasks' ? (
          <ContentTabBoundary fallback={<Empty description="任务预览加载失败" />}>
            <DomainView
              viewKey="inbox.tasks.preview"
              active={open && section === 'tasks'}
              fallback={
                <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="工作流任务暂未开放" />
              }
            />
          </ContentTabBoundary>
        ) : error ? (
          <RequestErrorState error={error} onRetry={() => void previewQuery.refetch()} />
        ) : (
          <Spin spinning={previewQuery.isLoading}>
            {previewQuery.data?.records.length === 0 && (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无未读消息" />
            )}
            {previewQuery.data?.records.map((record) => (
              <InboxPreviewItem
                key={inboxReceiptId(record)}
                title={record.title}
                summary={record.summary}
                time={record.receivedTime}
                unread={!record.readStatus}
                onClick={() => navigate(inboxReceiptKey(record))}
              />
            ))}
          </Spin>
        )}
      </div>
    </Drawer>
  );
}
