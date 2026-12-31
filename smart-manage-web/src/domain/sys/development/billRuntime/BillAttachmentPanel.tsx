import { useContext } from 'react';
import { BillEventContext } from './billEventContext';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import type { BusinessAttachment } from '@/domain/common/attachment/types';
import type { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import type { BillAttachmentSpec, BillRecord } from './types';

const sample: BusinessAttachment[] = [
  {
    id: 'sample',
    businessAttachmentId: 'sample',
    originalName: '示例材料.pdf',
    fileSize: 358400,
    mimeType: 'application/pdf',
    uploaderName: '张明',
    createTime: '2026-01-01 09:30:00',
    remark: '申请材料',
  },
];

interface Props {
  objectKey: string;
  spec: BillAttachmentSpec;
  record?: BillRecord;
  editor?: ReturnType<typeof useEditAttachments>;
  preview?: boolean;
  editable?: boolean;
}

/** 编辑、历史审批及设计预览共用同一附件面板，预览绝不访问文件服务。 */
export function BillAttachmentPanel({ objectKey, spec, record, editor, preview, editable }: Props) {
  const notify = useContext(BillEventContext);
  return (
    <BusinessAttachmentPanel
      resourceType={objectKey}
      options={spec}
      sample={preview}
      attachments={preview ? sample : (editor?.attachments ?? record?.attachments ?? [])}
      retainedAttachmentIds={record?.retainedAttachmentIds ?? undefined}
      editable={Boolean(editor && editable && !preview)}
      beforeUpload={(fileName, fileSize) =>
        notify({ event: 'form.beforeUpload', fileName, fileSize })
      }
      beforeRemove={(fileName, fileSize) =>
        notify({ event: 'form.beforeRemoveAttachment', fileName, fileSize })
      }
      onChange={(values, change) => {
        editor?.update(values, change);
        if (change === 'metadata') return;
        const file =
          change === 'upload'
            ? values.at(-1)
            : editor?.attachments.find((item) => !values.some((entry) => entry.id === item.id));
        notify({
          event: change === 'upload' ? 'form.afterUpload' : 'form.afterRemoveAttachment',
          fileName: file?.originalName,
          fileSize: file?.fileSize,
        });
      }}
      onUploadingChange={editor?.setUploading ?? (() => undefined)}
    />
  );
}
