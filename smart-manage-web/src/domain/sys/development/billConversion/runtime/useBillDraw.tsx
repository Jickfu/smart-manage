import { useState } from 'react';
import type { PermissionAction } from '@/domain/common/page/access/access';
import { useUserStore } from '@/stores/user';
import DrawDialog from './DrawDialog';
import type { DrawTarget } from './types';

import type { BillRecord } from '../../billRuntime/types';

interface Options {
  appendTo?: BillRecord;
  disabled?: boolean;
  objectKey: string;
  active: boolean;
  canCreate: boolean;
}

/** 目标列表只提供新增资格，不携带已选择的目标记录。打开弹框后再加载当前组织的可用规则。 */
export function useBillDraw({ objectKey, active, canCreate, appendTo, disabled }: Options) {
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const userId = useUserStore((state) => state.userInfo?.id);
  const [opened, setOpened] = useState<DrawTarget & { userId: string }>();
  const available = canCreate && !!orgId && !!userId;
  const current =
    opened &&
    available &&
    active &&
    opened.userId === userId &&
    opened.expectedOrgId === orgId &&
    opened.targetKey === objectKey;
  if (opened && !current) setOpened(undefined);
  const actions: PermissionAction[] = available
    ? [
        {
          key: 'bill-draw',
          label: appendTo ? '追加选单' : '选单生成',
          disabled: !active || disabled,
          onClick: () => {
            if (active) setOpened({ targetKey: objectKey, expectedOrgId: orgId, userId });
          },
        },
      ]
    : [];
  const dialog = opened && current && (
    <DrawDialog {...opened} appendTo={appendTo} onClose={() => setOpened(undefined)} />
  );
  return { actions, dialog };
}
