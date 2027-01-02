import { Button } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import type { BillActionResult, BillButtonCommand, BillRecord } from './types';

interface Props {
  command: BillButtonCommand;
  records: BillRecord[];
  results: BillActionResult[];
  preview: boolean;
  blocked: boolean;
  pending: boolean;
  close: () => void;
  submit: () => void;
}

export default function BillActionReport({
  command,
  records,
  results,
  preview,
  blocked,
  pending,
  close,
  submit,
}: Props) {
  const successful = results.filter((item) => item.success);
  const count = successful.length;
  const numbers = new Map(records.map((record) => [record.id, record.number]));
  return (
    <AppModal
      open
      title={command.name + (preview ? ' · 变更预览' : ' · 执行结果')}
      width={760}
      closeDisabled={pending}
      onCancel={() => {
        if (!pending) close();
      }}
      footer={
        preview ? (
          <>
            <Button onClick={close} disabled={pending}>
              取消
            </Button>
            <Button
              type="primary"
              onClick={submit}
              loading={pending}
              disabled={blocked || !count || !successful.some((item) => item.changes.length)}
            >
              确认执行
            </Button>
          </>
        ) : (
          <Button onClick={close}>关闭</Button>
        )
      }
    >
      <div className="sm-app-modal-content">
        <p>
          {preview ? '预检通过' : '成功'} {count} 张，失败 {results.length - count} 张。
          {results.length > 1 &&
            (command.batchMode === 'EACH'
              ? '逐单提交，失败不影响其他单据。'
              : '整组提交，任一单据失败则全部回滚。')}
        </p>
        {results.map((result) => (
          <section key={result.id}>
            <strong>
              {numbers.get(result.id)} · {result.message}
            </strong>
            {result.executionId && <div>执行标识 {result.executionId}</div>}
            {preview && result.success && !result.changes.length && (
              <div>已全部分配，无需补齐。</div>
            )}
            {result.changes.map((change, index) => (
              <div key={index}>
                {change.parentPosition && '父行 ' + change.parentPosition + ' / '}
                {change.entity}
                {change.position && '第 ' + change.position + ' 行'} ·{' '}
                {change.inserted ? '新增' : '回填'} {change.field}{' '}
                {String(change.value ?? '（清空）')}
              </div>
            ))}
          </section>
        ))}
      </div>
    </AppModal>
  );
}
