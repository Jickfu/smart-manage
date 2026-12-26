import { Button } from 'antd';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { documentNumberLabel } from './presentation';
import { instanceAccess } from './permissions';

/** 日志、历史和任务列表复用同一轮的只读详情页签。 */
export function useInstanceLink(appNumber: string) {
  const access = usePermissionAccess(instanceAccess.prefix);
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  return (id: string, number: string, currentNumber?: string | null) => {
    const label = documentNumberLabel(number, currentNumber) || id;
    return access.can(instanceAccess.permissions.detail) ? (
      <Button
        size="small"
        title={label}
        type="link"
        onClick={() =>
          openBillTab(appNumber, 'workflow/process/instance/detail', id, OperationType.VIEW)
        }
      >
        {label}
      </Button>
    ) : (
      <span title={label}>{label}</span>
    );
  };
}
