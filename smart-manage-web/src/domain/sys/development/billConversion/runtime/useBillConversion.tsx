import { useState } from 'react';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useUserStore } from '@/stores/user';
import type { AllocationSource } from './types';
import PushDialog from './PushDialog';
import RelationsDialog from './RelationsDialog';

interface Options {
  objectKey: string;
  record?: { id: string; number: string; version: number };
  active: boolean;
  canRead: boolean;
  pushBlocked?: boolean;
  records?: AllocationSource[];
  onPushed?: () => void;
}

/** 两种单据都只传当前记录身份和版本，转换时由服务端按调用者重新读取源单。 */
export function useBillConversion({
  objectKey,
  record: single,
  records,
  active,
  canRead,
  pushBlocked,
  onPushed,
}: Options) {
  const record = single ?? records?.[0];
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const userId = useUserStore((state) => state.userInfo?.id);
  const [opened, setOpened] = useState<{
    mode: 'push' | 'relations';
    objectKey: string;
    orgId: string;
    userId: string;
    id: string;
    version: number;
    number: string;
  }>();
  const available = canRead && !!orgId && !!userId;
  const enabled = active && available && !!record;
  if (
    opened &&
    (!enabled ||
      opened.objectKey !== objectKey ||
      opened.id !== record.id ||
      opened.userId !== userId ||
      opened.orgId !== orgId)
  ) {
    setOpened(undefined);
  }
  const open = (mode: 'push' | 'relations') => {
    if (!enabled || (mode === 'push' && pushBlocked)) return;
    setOpened({
      mode,
      objectKey,
      orgId,
      userId,
      id: record.id,
      number: record.number,
      version: record.version,
    });
  };
  const actions: PermissionAction[] = available
    ? [
        {
          key: 'bill-push',
          label: '下推',
          disabled: !enabled || pushBlocked,
          onClick: () => open('push'),
        },
        {
          key: 'bill-relations',
          label: '上下游',
          disabled: !enabled || !single,
          onClick: () => open('relations'),
        },
      ]
    : [];
  const onClose = () => setOpened(undefined);
  const bill = opened && { objectKey, id: opened.id, expectedOrgId: opened.orgId };
  const dialog =
    opened &&
    bill &&
    enabled &&
    (opened.mode === 'push' ? (
      <PushDialog
        bill={bill}
        records={records}
        userId={opened.userId}
        number={records && records.length > 1 ? records.length + ' 张源单' : opened.number}
        version={opened.version}
        onClose={onClose}
        onPushed={onPushed}
      />
    ) : (
      <RelationsDialog
        version={opened.version}
        bill={bill}
        number={opened.number}
        onClose={onClose}
      />
    ));
  return { actions, available, dialog };
}
