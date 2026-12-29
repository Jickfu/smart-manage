import { useState } from 'react';
import { DomainView } from '../registry/DomainView';
import { getDomainViewActions } from '../registry/domainExtensions';
import type { BillHistoryItem, DomainViewAction } from '../registry/domainExtensions';
import type { PermissionAction } from '../page/access/access';
import './billHistory.css';

interface Options {
  viewKey: string;
  businessType: string;
  record?: { id: string; currentInstanceId?: string };
  active: boolean;
  canRead: boolean;
  list?: boolean;
  loadHistory: (id: string) => Promise<BillHistoryItem[]>;
  onReturn: () => void;
}

/** 将可选领域提供的历史入口嵌入列表或编辑页，保留原页选择、草稿和关闭保护。 */
export function useBillHistory({
  viewKey,
  businessType,
  record,
  active,
  canRead,
  list,
  loadHistory,
  onReturn,
}: Options) {
  const commands = getDomainViewActions(viewKey);
  const [selection, setSelection] = useState<{
    action: DomainViewAction;
    billId: string;
    instanceId: string;
    explicit: boolean;
  }>();
  // 权限失效或选择变化后不复用上次打开的单据。
  const current = canRead && record?.currentInstanceId ? record : undefined;
  if (selection && selection.billId !== current?.id) setSelection(undefined);
  const open = (action: DomainViewAction, instanceId?: string, explicit = false) => {
    if (active && current && instanceId) {
      setSelection({ action, billId: current.id, instanceId, explicit });
    }
  };
  const actions: PermissionAction[] =
    canRead && (list || current)
      ? (commands?.map((command) => ({
          key: command.key,
          label: command.label,
          disabled: !active || !current,
          onClick: () => open(command, current?.currentInstanceId),
        })) ?? [{ key: 'history-unavailable', label: '待扩展', disabled: true, onClick: () => {} }])
      : [];
  const content =
    selection && current && commands ? (
      <DomainView
        key={selection.action.key + ':' + selection.instanceId}
        viewKey={viewKey}
        resourceId={selection.instanceId}
        active={active}
        context={{
          businessType,
          businessId: current.id,
          initialMode: selection.action.key,
          // 当前单据可能是跨页或编辑快照，仅用户明确选定的历史记录才固定实例。
          ...(selection.explicit ? { historySelection: 'explicit' } : {}),
        }}
        loadHistory={loadHistory}
        onSelectHistory={(key, instanceId) => {
          const action = commands.find((item) => item.key === key);
          if (action) open(action, instanceId, true);
        }}
        onCompleted={onReturn}
        onBack={() => {
          setSelection(undefined);
          if (!selection.action.dialog) onReturn();
        }}
      />
    ) : null;
  return {
    actions,
    available: canRead && !!commands,
    view: selection?.action.dialog ? null : content,
    dialog: selection?.action.dialog ? content : null,
  };
}
