import { Button } from 'antd';
import { useState } from 'react';
import { usePrintAction } from './usePrintAction';
import { printApi, type PrintTarget } from './api';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';
export function ReportOutputActions({
  target,
  canPrint,
  canExport,
}: {
  target: PrintTarget;
  canPrint: boolean;
  canExport: boolean;
}) {
  const print = usePrintAction(target, canPrint, false);
  const [busy, setBusy] = useState(false);
  const feedback = useOperationFeedback();
  async function download() {
    setBusy(true);
    try {
      await downloadFileArtifact(await printApi.generate(target));
    } catch (error) {
      feedback.fromError(error, '导出报表失败');
    } finally {
      setBusy(false);
    }
  }
  return (
    <>
      {canExport && (
        <Button loading={busy} onClick={() => void download()}>
          全量导出
        </Button>
      )}
      {print.actions.map((action) => (
        <Button key={action.key} onClick={() => action.onClick?.()}>
          {action.label}
        </Button>
      ))}
      {print.dialog}
    </>
  );
}
