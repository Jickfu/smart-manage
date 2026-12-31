import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEffect, useLayoutEffect, useRef, useState } from 'react';
import { Button, Empty, Image, Input, Modal, Popover, Progress, Tooltip, Upload } from 'antd';
import FileImageOutlined from '@ant-design/icons/FileImageOutlined';
import FilePdfOutlined from '@ant-design/icons/FilePdfOutlined';
import PaperClipOutlined from '@ant-design/icons/PaperClipOutlined';
import UploadOutlined from '@ant-design/icons/UploadOutlined';
import type { UploadProps } from 'antd';
import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import { businessAttachmentApi } from './api';
import type { BusinessAttachment, BusinessAttachmentOptions } from './types';
import './BusinessAttachmentPanel.css';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

interface BusinessAttachmentPanelProps {
  resourceType: string;
  attachments: BusinessAttachment[];
  editable: boolean;
  options?: BusinessAttachmentOptions;
  /** 示例材料只有展示数据，不能发起任何文件请求。 */
  sample?: boolean;
  /** 历史快照引用的附件仍可从当前草稿移除，但不得改动原文件和备注。 */
  retainedAttachmentIds?: readonly string[];
  onUploadingChange: (uploading: boolean) => void;
  beforeUpload?: (name: string, size: number) => boolean;
  beforeRemove?: (name: string, size?: number) => boolean;
  onChange: (
    attachments: BusinessAttachment[],
    changeType: 'upload' | 'delete' | 'metadata' | 'detach',
  ) => void;
}

interface PendingUpload {
  uid: string;
  name: string;
  size?: number;
  percent: number;
  controller: AbortController;
}

interface PreviewState {
  name: string;
  mimeType?: string;
  url: string;
}

function formatFileSize(bytes?: number) {
  if (bytes === undefined) return '-';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`;
}

function attachmentIcon(attachment: Pick<BusinessAttachment, 'mimeType'>) {
  if (attachment.mimeType?.startsWith('image/')) return <FileImageOutlined />;
  if (attachment.mimeType === 'application/pdf') return <FilePdfOutlined />;
  return <PaperClipOutlined />;
}

function isPreviewable(attachment: BusinessAttachment) {
  return [
    'image/jpeg',
    'image/png',
    'image/gif',
    'image/webp',
    'image/bmp',
    'application/pdf',
  ].includes(attachment.mimeType ?? '');
}

export function BusinessAttachmentPanel({
  resourceType,
  attachments,
  editable,
  retainedAttachmentIds = [],
  options: {
    showUploader = true,
    showTime = true,
    allowRemark = true,
    maxCount,
    requiredOnSubmit,
  } = {},
  sample = false,
  onUploadingChange,
  beforeUpload,
  beforeRemove,
  onChange,
}: BusinessAttachmentPanelProps) {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const latest = useRef({ attachments, onChange });
  const previewUrlRef = useRef<string | undefined>(undefined);
  const previewRequest = useRef<AbortController | undefined>(undefined);
  const [pendingUploads, setPendingUploads] = useState<PendingUpload[]>([]);
  const uploadControllers = useRef(new Set<AbortController>());
  const [preview, setPreview] = useState<PreviewState>();

  useLayoutEffect(() => {
    // 上传期间详情可能刷新，最新附件列表和记录其来源的回调必须成对使用。
    latest.current = { attachments, onChange };
  }, [attachments, onChange]);

  const updateAttachments: BusinessAttachmentPanelProps['onChange'] = (values, changeType) => {
    // 同一批上传可在下一次渲染前陆续完成，后一个结果必须保留前一个文件。
    latest.current.attachments = values;
    latest.current.onChange(values, changeType);
  };

  useEffect(() => {
    const active = uploadControllers.current;
    return () => {
      active.forEach((controller) => controller.abort());
      previewRequest.current?.abort();
      if (previewUrlRef.current) URL.revokeObjectURL(previewUrlRef.current);
    };
  }, []);

  const replaceAttachment = (updated: BusinessAttachment) => {
    // 保存单据时 TEMP 可能已转正。迟到的备注响应只更新同一关联的备注，不能恢复旧上传会话。
    const nextAttachments = latest.current.attachments.map((attachment) =>
      attachment.id === updated.id &&
      attachment.businessAttachmentId === updated.businessAttachmentId
        ? { ...attachment, remark: updated.remark }
        : attachment,
    );
    updateAttachments(nextAttachments, 'metadata');
  };

  const downloadAttachment = async (attachment: BusinessAttachment) => {
    try {
      const access = await businessAttachmentApi.downloadAccess(
        attachment.id,
        attachment.uploadSessionId,
      );
      if (access.directUrl) {
        window.open(access.directUrl, '_blank', 'noopener,noreferrer');
        return;
      }
      const blob = await businessAttachmentApi.download(attachment.id, attachment.uploadSessionId);
      downloadBlob(blob, attachment.originalName);
    } catch (error) {
      feedback.fromError(error, '附件下载失败');
    }
  };

  const previewAttachment = async (attachment: BusinessAttachment) => {
    previewRequest.current?.abort();
    const controller = new AbortController();
    previewRequest.current = controller;
    try {
      const blob = await businessAttachmentApi.preview(
        attachment.id,
        attachment.uploadSessionId,
        controller.signal,
      );
      // 用户可能已切换或关闭预览，迟到的响应不能再创建 URL 或打开弹窗。
      if (controller.signal.aborted) return;
      const url = URL.createObjectURL(blob);
      if (previewUrlRef.current) URL.revokeObjectURL(previewUrlRef.current);
      previewUrlRef.current = url;
      setPreview({ name: attachment.originalName, mimeType: attachment.mimeType, url });
    } catch (error) {
      if (!controller.signal.aborted) feedback.fromError(error, '附件预览失败');
    }
  };

  const deleteAttachment = (attachment: BusinessAttachment) => {
    if (beforeRemove?.(attachment.originalName, attachment.fileSize) === false) return;
    if (retainedAttachmentIds.includes(attachment.id)) {
      updateAttachments(
        latest.current.attachments.filter((item) => item.id !== attachment.id),
        'detach',
      );
      return;
    }
    void confirmOperation({
      type: 'delete',
      title: '确认删除附件？',
      description: `附件：${JSON.stringify(attachment.originalName)}。\n删除会立即生效，取消或关闭当前表单也无法恢复。`,
      confirmText: '删除',
      cancelText: '取消',
      onConfirm: async () => {
        try {
          await businessAttachmentApi.delete(attachment.id, attachment.uploadSessionId);
          const nextAttachments = latest.current.attachments.filter(
            (item) => item.id !== attachment.id,
          );
          updateAttachments(nextAttachments, 'delete');
        } catch (error) {
          feedback.fromError(error, '附件删除失败');
          throw error;
        }
      },
    });
  };

  const customRequest: UploadProps['customRequest'] = async ({
    file,
    onProgress,
    onSuccess,
    onError,
  }) => {
    // antd 的 maxCount 只裁剪内部列表。已有正式件、临时件和并发上传都需要占用名额。
    if (
      maxCount != null &&
      latest.current.attachments.length + uploadControllers.current.size >= maxCount
    ) {
      const message = '最多允许上传' + maxCount + '件附件';
      feedback.warning(message);
      onError?.(new Error(message));
      return;
    }
    const uploadFile = file as File & { uid: string };
    if (beforeUpload?.(uploadFile.name, uploadFile.size) === false) {
      onError?.(new Error('上传前校验未通过'));
      return;
    }
    const controller = new AbortController();
    const pending: PendingUpload = {
      uid: uploadFile.uid,
      name: uploadFile.name,
      size: uploadFile.size,
      percent: 0,
      controller,
    };
    uploadControllers.current.add(controller);
    onUploadingChange(true);
    setPendingUploads((items) => [...items, pending]);
    try {
      const attachment = await businessAttachmentApi.upload(resourceType, uploadFile, {
        signal: controller.signal,
        onProgress: (percent) => {
          setPendingUploads((items) =>
            items.map((item) => (item.uid === uploadFile.uid ? { ...item, percent } : item)),
          );
          onProgress?.({ percent });
        },
      });
      if (controller.signal.aborted) return;
      updateAttachments([...latest.current.attachments, attachment], 'upload');
      onSuccess?.(attachment);
    } catch (error) {
      if (!controller.signal.aborted) {
        feedback.fromError(error, '附件上传失败');
        onError?.(error as Error);
      }
    } finally {
      // 多文件并行上传时，必须等最后一个文件结束后才允许保存。
      uploadControllers.current.delete(controller);
      if (uploadControllers.current.size === 0) onUploadingChange(false);
      setPendingUploads((items) => items.filter((item) => item.uid !== uploadFile.uid));
    }
  };

  const closePreview = () => {
    previewRequest.current?.abort();
    if (previewUrlRef.current) URL.revokeObjectURL(previewUrlRef.current);
    previewUrlRef.current = undefined;
    setPreview(undefined);
  };

  const full = maxCount != null && attachments.length + pendingUploads.length >= maxCount;
  return (
    <div className="sm-business-attachment-panel">
      {editable && !sample && (
        <div className="sm-business-attachment-toolbar">
          <Upload multiple disabled={full} showUploadList={false} customRequest={customRequest}>
            <Button disabled={full} icon={<UploadOutlined />}>
              上传附件
            </Button>
          </Upload>
          {(requiredOnSubmit || maxCount != null) && (
            <span className="sm-business-attachment-hint">
              {[requiredOnSubmit && '提交时必传', maxCount != null && '最多' + maxCount + '件']
                .filter(Boolean)
                .join('，')}
            </span>
          )}
        </div>
      )}

      {attachments.length === 0 && pendingUploads.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无附件" />
      ) : (
        <div className="sm-business-attachment-list">
          {pendingUploads.map((pending) => (
            <div className="sm-business-attachment-item is-uploading" key={pending.uid}>
              <span className="sm-business-attachment-icon">
                <PaperClipOutlined />
              </span>
              <div className="sm-business-attachment-file">
                <span className="sm-business-attachment-name">{pending.name}</span>
                <span className="sm-business-attachment-size">
                  ({formatFileSize(pending.size)})
                </span>
                <Progress percent={pending.percent} size="small" showInfo={false} />
              </div>
              <Button type="link" onClick={() => pending.controller.abort()}>
                取消上传
              </Button>
            </div>
          ))}

          {attachments.map((attachment) => (
            <div className="sm-business-attachment-item" key={attachment.id}>
              <span className="sm-business-attachment-icon">{attachmentIcon(attachment)}</span>
              <div className="sm-business-attachment-file">
                <Tooltip title={attachment.originalName}>
                  <span className="sm-business-attachment-name">{attachment.originalName}</span>
                </Tooltip>
                <span className="sm-business-attachment-size">
                  ({formatFileSize(attachment.fileSize)})
                </span>
                {!sample && (
                  <span className="sm-business-attachment-actions">
                    {/* 只读主单和审批页仍可查阅材料，保存中的整体交互由 EditPage 的 inert 冻结。 */}
                    {isPreviewable(attachment) && (
                      <Button
                        type="link"
                        disabled={false}
                        onClick={() => previewAttachment(attachment)}
                      >
                        预览
                      </Button>
                    )}
                    <Button
                      type="link"
                      disabled={false}
                      onClick={() => downloadAttachment(attachment)}
                    >
                      下载
                    </Button>
                    {editable && (
                      <Button type="link" danger onClick={() => deleteAttachment(attachment)}>
                        {retainedAttachmentIds.includes(attachment.id) ? '从本单移除' : '删除'}
                      </Button>
                    )}
                  </span>
                )}
              </div>
              {showUploader && (
                <span className="sm-business-attachment-uploader">
                  {attachment.uploaderName || '-'}
                </span>
              )}
              {showTime && (
                <span className="sm-business-attachment-time">{attachment.createTime || '-'}</span>
              )}
              {allowRemark && (
                <div className="sm-business-attachment-remark">
                  {editable && !sample && !retainedAttachmentIds.includes(attachment.id) ? (
                    <AttachmentRemarkEditor attachment={attachment} onUpdated={replaceAttachment} />
                  ) : (
                    <Tooltip title={attachment.remark}>
                      <span>{attachment.remark || '-'}</span>
                    </Tooltip>
                  )}
                </div>
              )}
            </div>
          ))}
        </div>
      )}

      <Modal
        open={Boolean(preview)}
        title={preview?.name}
        footer={null}
        onCancel={closePreview}
        width="80vw"
      >
        {preview?.mimeType?.startsWith('image/') ? (
          <Image
            className="sm-business-attachment-preview-image"
            src={preview.url}
            alt={preview.name}
            preview={false}
          />
        ) : preview ? (
          <iframe
            className="sm-business-attachment-preview-pdf"
            src={preview.url}
            title={preview.name}
          />
        ) : null}
      </Modal>
    </div>
  );
}

function AttachmentRemarkEditor({
  attachment,
  onUpdated,
}: {
  attachment: BusinessAttachment;
  onUpdated: (attachment: BusinessAttachment) => void;
}) {
  const feedback = useOperationFeedback();
  const [open, setOpen] = useState(false);
  const [remark, setRemark] = useState(attachment.remark ?? '');
  const [saving, setSaving] = useState(false);

  const saveRemark = async () => {
    try {
      setSaving(true);
      const updated = await businessAttachmentApi.updateRemark(
        attachment.id,
        attachment.businessAttachmentId,
        remark,
        attachment.uploadSessionId,
      );
      onUpdated(updated);
      setOpen(false);
    } catch (error) {
      feedback.fromError(error, '附件备注保存失败');
    } finally {
      setSaving(false);
    }
  };

  return (
    <Popover
      open={open}
      trigger="click"
      onOpenChange={(nextOpen) => {
        if (saving) return;
        setOpen(nextOpen);
        if (nextOpen) setRemark(attachment.remark ?? '');
      }}
      content={
        <div className="sm-business-attachment-remark-editor">
          <Input.TextArea
            disabled={saving}
            value={remark}
            maxLength={500}
            showCount
            rows={3}
            onChange={(event) => setRemark(event.target.value)}
          />
          <div className="sm-business-attachment-remark-actions">
            <Button disabled={saving} onClick={() => setOpen(false)}>
              取消
            </Button>
            <Button type="primary" loading={saving} onClick={saveRemark}>
              确定
            </Button>
          </div>
        </div>
      }
    >
      <Button type="link" className="sm-business-attachment-remark-trigger">
        {attachment.remark || '备注'}
      </Button>
    </Popover>
  );
}
