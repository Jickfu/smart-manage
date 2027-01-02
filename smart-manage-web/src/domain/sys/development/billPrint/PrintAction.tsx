import './print.css';
import { useEffect, useRef, useState } from 'react';
import { Button, Flex, Select, Spin, Typography } from 'antd';
import { useQuery } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { downloadFileArtifact, type FileArtifactReference } from '@/domain/common/fileArtifactApi';

import { printApi, type PrintTarget } from './api';

export function PdfPreview({
  blob,
  onClose,
  download,
}: {
  blob: Blob;
  onClose: () => void;
  download?: () => void;
}) {
  const frame = useRef<HTMLIFrameElement>(null);
  const feedback = useOperationFeedback();
  useEffect(() => {
    const objectUrl = URL.createObjectURL(blob);
    if (frame.current) frame.current.src = objectUrl;
    return () => URL.revokeObjectURL(objectUrl);
  }, [blob]);
  return (
    <AppModal
      open
      width={980}
      title={download ? '打印预览' : '示例预览'}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>关闭</Button>
          {download && <Button onClick={download}>下载 PDF</Button>}
          {download && (
            <Button
              type="primary"
              onClick={() => {
                try {
                  frame.current?.contentWindow?.print();
                } catch {
                  feedback.warning('请使用预览工具栏的打印命令');
                }
              }}
            >
              打印
            </Button>
          )}
        </>
      }
    >
      <iframe ref={frame} title="PDF 预览" className="sm-print-pdf" />
    </AppModal>
  );
}

export function PrintDialog({ target, onClose }: { target: PrintTarget; onClose: () => void }) {
  const feedback = useOperationFeedback();
  const [key, setKey] = useState<string>();
  const [busy, setBusy] = useState(false);
  const [result, setResult] = useState<{ file: FileArtifactReference; blob: Blob }>();
  const choices = useQuery({
    queryKey: ['printChoices', target.key, target.purpose, target.version],
    queryFn: ({ signal }) => printApi.choices(target, signal),
    gcTime: 0,
    retry: false,
    meta: { errorPresentation: 'local-initial' },
  });
  const selected =
    choices.data?.find((item) => item.key === key) ??
    choices.data?.find((item) => item.preferred) ??
    choices.data?.[0];
  async function preview() {
    if (!selected || busy) return;
    setBusy(true);
    try {
      const file = await printApi.generate(target, selected);
      const blob = await printApi.download(file.id);
      setResult({ file, blob });
    } catch (error) {
      feedback.fromError(error, '生成预览失败');
    } finally {
      setBusy(false);
    }
  }
  if (result)
    return (
      <PdfPreview
        blob={result.blob}
        onClose={onClose}
        download={() =>
          void downloadFileArtifact(result.file).catch((error) =>
            feedback.fromError(error, '下载失败'),
          )
        }
      />
    );
  return (
    <AppModal
      open
      title="打印"
      width={520}
      closeDisabled={busy}
      onCancel={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            取消
          </Button>
          <Button type="primary" disabled={!selected} loading={busy} onClick={() => void preview()}>
            预览
          </Button>
        </>
      }
    >
      {choices.error ? (
        <RequestErrorState error={choices.error} onRetry={() => void choices.refetch()} />
      ) : choices.isPending ? (
        <Spin />
      ) : (
        <Flex vertical gap="middle">
          <Typography.Text>
            {target.report
              ? '使用本次筛选条件重新读取全部结果'
              : '使用所选 ' + target.ids?.length + ' 张单据的已保存数据'}
          </Typography.Text>
          {selected ? (
            <Select
              aria-label="打印模板"
              value={selected.key}
              onChange={setKey}
              options={choices.data.map((item) => ({
                value: item.key,
                label: item.name + ' · V' + item.version + (item.preferred ? ' · 默认' : ''),
              }))}
            />
          ) : (
            <Typography.Text type="secondary">
              当前版本没有可用模板，请在应用开发中核对绑定和发布状态。
            </Typography.Text>
          )}
        </Flex>
      )}
    </AppModal>
  );
}
