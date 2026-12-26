import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useEffect, useMemo, useRef } from 'react';
import { Button, Upload } from 'antd';
import PlusOutlined from '@ant-design/icons/PlusOutlined';
import type { UploadFile } from 'antd';
import { resolveAssetUrl } from '@/utils/assetUrl';
import { uiConfigApi } from './api';

interface ImageAttachmentFieldProps {
  attachmentId?: string | null;
  imageUrl?: string | null;
  disabled: boolean;
  readOnly: boolean;
  uploading: boolean;
  beginUpload: () => boolean;
  finishUpload: () => void;
  onChange: (
    attachmentId: string | null,
    imageUrl: string | null,
    uploadSessionId?: string,
  ) => void;
}

export function ImageAttachmentField({
  attachmentId,
  imageUrl,
  disabled,
  readOnly,
  uploading,
  beginUpload,
  finishUpload,
  onChange,
}: ImageAttachmentFieldProps) {
  const feedback = useOperationFeedback();
  const mounted = useRef(true);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  const resolvedImageUrl = resolveAssetUrl(imageUrl);
  useEffect(
    () => () => {
      if (imageUrl?.startsWith('blob:')) URL.revokeObjectURL(imageUrl);
    },
    [imageUrl],
  );
  const fileList = useMemo<UploadFile[]>(
    () =>
      attachmentId || imageUrl
        ? [
            {
              uid: attachmentId ?? imageUrl!,
              name: '当前图片',
              status: 'done',
              url: resolvedImageUrl,
              thumbUrl: resolvedImageUrl,
            },
          ]
        : [],
    [attachmentId, imageUrl, resolvedImageUrl],
  );
  const upload = async (file: File) => {
    if (disabled || readOnly || !beginUpload()) return;
    try {
      const attachment = await uiConfigApi.uploadImage(file);
      // 页面关闭后不创建预览或回填旧表单，临时附件仍由服务端过期清理。
      if (!mounted.current) return;
      onChange(attachment.id, URL.createObjectURL(file), attachment.uploadSessionId);
    } catch (error) {
      if (mounted.current) feedback.fromError(error, '图片上传失败');
    } finally {
      finishUpload();
    }
  };
  if (readOnly) {
    return resolvedImageUrl ? (
      <a href={resolvedImageUrl} target="_blank" rel="noopener noreferrer">
        <img className="sm-ui-config-image" src={resolvedImageUrl} alt="查看当前图片" />
      </a>
    ) : (
      <span>使用默认图片</span>
    );
  }
  return (
    <Upload
      accept="image/png,image/jpeg,image/webp,image/gif"
      listType="picture-card"
      maxCount={1}
      fileList={fileList}
      beforeUpload={(file) => {
        if (!file.type.startsWith('image/')) {
          feedback.warning('只能上传图片文件');
          return Upload.LIST_IGNORE;
        }
        // 图片与其他附件共用全局大小和内容校验，以服务端当前配置为准。
        void upload(file);
        return Upload.LIST_IGNORE;
      }}
      disabled={disabled}
      onPreview={(file) => {
        if (file.url) window.open(file.url, '_blank', 'noopener,noreferrer');
      }}
      onChange={({ file }) => {
        // 上传成功由自定义请求回填，列表只向表单同步用户主动移除的图片。
        if (!disabled && file.status === 'removed') onChange(null, null);
      }}
    >
      {fileList.length === 0 && (
        <Button type="text" icon={<PlusOutlined />} disabled={disabled} loading={uploading}>
          上传
        </Button>
      )}
    </Upload>
  );
}
