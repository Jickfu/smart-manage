import { useMemo } from 'react';
import { getWorkspace, useWorkbenchStore } from '@/stores/workbench';
import { createBillTabKey } from '../tab/tabKeys';
import { OperationType } from '../types';
import type { PageComponentProps } from '../types';

type EditTabLifecycleProps = Pick<
  PageComponentProps,
  'appNumber' | 'tabKey' | 'componentKey' | 'operationType'
>;

/** 独立于 React 渲染的页签动作，所有状态变更仍通过工作台正式操作完成。 */
export function createEditTabLifecycle({
  appNumber,
  tabKey,
  componentKey,
  operationType,
}: EditTabLifecycleProps) {
  const isAddNew = operationType === OperationType.ADDNEW;
  return {
    isAddNew,
    promoteToPersistedTab(
      savedId: string,
      nextOperation: OperationType.EDIT | OperationType.VIEW = OperationType.EDIT,
    ) {
      // 已有单据提交后也要切换到只读模式，普通保存则保留原页签。
      if (!isAddNew && nextOperation === OperationType.EDIT) return;
      const nextKey = createBillTabKey(componentKey, savedId);
      const workbench = useWorkbenchStore.getState();
      // 远端保存期间原页签可能已关闭；不能激活不存在的目标页签。
      if (
        !getWorkspace(workbench.workspaces, appNumber)?.contentTabs.some(
          (tab) => tab.key === tabKey,
        )
      ) {
        throw new Error('待同步的编辑页签已关闭');
      }
      workbench.replaceContentTab(appNumber, tabKey, {
        key: nextKey,
        closable: true,
        componentKey,
        pageType: 'EDIT',
        operationType: nextOperation,
        billId: savedId,
      });
      // 保存期间用户可能切换过页签，保留原有保存后激活真实单据的行为。
      workbench.activateContentTab(appNumber, nextKey);
    },
    exit: () => useWorkbenchStore.getState().removeContentTab(appNumber, tabKey),
  };
}

/** 只负责新增识别、临时页签晋升和退出，不持有领域保存或缓存语义。 */
export function useEditTabLifecycle({
  appNumber,
  tabKey,
  componentKey,
  operationType,
}: EditTabLifecycleProps) {
  return useMemo(
    () => createEditTabLifecycle({ appNumber, tabKey, componentKey, operationType }),
    [appNumber, tabKey, componentKey, operationType],
  );
}
