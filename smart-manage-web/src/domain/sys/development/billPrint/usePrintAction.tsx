import { useState } from 'react';
import { PrintDialog } from './PrintAction';
import type { PrintTarget } from './api';
import type { PermissionAction } from '@/domain/common/page/access/access';
export function usePrintAction(target: PrintTarget, allowed: boolean, disabled: boolean) {
  const [selected, setSelected] = useState<PrintTarget>();
  const actions: PermissionAction[] = allowed
    ? [
        {
          key: 'print',
          label: '打印',
          disabled: disabled || (!target.report && !target.ids?.length),
          onClick: () => setSelected(target),
        },
      ]
    : [];
  return {
    actions,
    dialog:
      allowed && selected ? (
        <PrintDialog target={selected} onClose={() => setSelected(undefined)} />
      ) : null,
  };
}
