import { Button, Spin } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import type { ReactNode } from 'react';
import AppModal from '@/domain/common/component/AppModal';
import './AuthorizationQueryModal.css';

interface Props {
  title: string;
  onClose: () => void;
  query: {
    data: unknown;
    isPending: boolean;
    error: Error | null;
    refetch: () => Promise<unknown>;
  };
  children: ReactNode;
}

export default function AuthorizationQueryModal({ title, query, onClose, children }: Props) {
  const error = getBlockingQueryError(query);
  return (
    <AppModal
      open
      title={title}
      width={960}
      onCancel={onClose}
      bodyMode="fixed"
      footer={<Button onClick={onClose}>关闭</Button>}
    >
      <div className="sm-authorization-content">
        {error ? (
          <RequestErrorState error={error} onRetry={() => void query.refetch()} />
        ) : query.isPending ? (
          <Spin />
        ) : (
          children
        )}
      </div>
    </AppModal>
  );
}
