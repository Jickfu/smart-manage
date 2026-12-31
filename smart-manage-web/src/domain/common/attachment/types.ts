export interface BusinessAttachment {
  id: string;
  businessAttachmentId: string;
  originalName: string;
  fileSize?: number;
  mimeType?: string;
  fileExt?: string;
  isTemp?: boolean;
  uploadSessionId?: string;
  createTime?: string;
  uploaderId?: string;
  uploaderName?: string;
  remark?: string;
}

export interface AttachmentDownloadAccess {
  directUrl?: string;
}

export interface BusinessAttachmentFormValues {
  attachmentIds: string[];
  attachmentUploadSessions: Record<string, string>;
}

/** 业务单据可以设置呈现和选材件数。格式、大小和有效期由全局配置维护。 */
export interface BusinessAttachmentOptions {
  maxCount?: number | null;
  requiredOnSubmit?: boolean;
  showUploader?: boolean;
  showTime?: boolean;
  allowRemark?: boolean;
}
