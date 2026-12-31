import { useState } from 'react';
import type {
  BusinessAttachment,
  BusinessAttachmentFormValues,
} from '@/domain/common/attachment/types';

interface AttachmentResource {
  resourceType: string;
  initialAttachments?: BusinessAttachment[];
}

export function buildAttachmentFormValues(
  values: Record<string, unknown>,
  attachments: BusinessAttachment[],
): Record<string, unknown> & BusinessAttachmentFormValues {
  return {
    ...values,
    attachmentIds: attachments.map((attachment) => attachment.id),
    attachmentUploadSessions: Object.fromEntries(
      attachments
        .filter((attachment) => attachment.isTemp && attachment.uploadSessionId)
        .map((attachment) => [attachment.id, attachment.uploadSessionId!]),
    ),
  };
}

export function useEditAttachments(
  resource: AttachmentResource | undefined,
  captureSnapshot: () => void,
) {
  const [dirtyRevision, setDirtyRevision] = useState(0);
  const [uploading, setUploading] = useState(false);
  const [state, setState] = useState<{
    source: BusinessAttachment[] | undefined;
    values: BusinessAttachment[];
  }>({ source: undefined, values: [] });
  const attachments =
    state.source === resource?.initialAttachments
      ? state.values
      : (resource?.initialAttachments ?? []);

  return {
    attachments,
    dirtyRevision,
    uploading,
    setUploading,
    withValues: (values: Record<string, unknown>) =>
      resource ? buildAttachmentFormValues(values, attachments) : values,
    update: (
      values: BusinessAttachment[],
      changeType: 'upload' | 'delete' | 'metadata' | 'detach',
    ) => {
      // 上传和移除留档件均须保存主单。即时删除或修改备注则不产生待保存的编辑。
      if (changeType === 'upload' || changeType === 'detach') {
        captureSnapshot();
        setDirtyRevision((revision) => revision + 1);
      }
      setState({ source: resource?.initialAttachments, values });
    },
  };
}
