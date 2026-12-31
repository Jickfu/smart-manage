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
  return (
    <BusinessAttachmentPanel
      resourceType={objectKey}
      options={spec}
      sample={preview}
      attachments={preview ? sample : (editor?.attachments ?? record?.attachments ?? [])}
      retainedAttachmentIds={record?.retainedAttachmentIds ?? undefined}
      editable={Boolean(editor && editable && !preview)}
      onChange={editor?.update ?? (() => undefined)}
      onUploadingChange={editor?.setUploading ?? (() => undefined)}
    />
  );
}
