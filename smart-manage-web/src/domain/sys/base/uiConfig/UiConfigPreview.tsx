import { Form, Watermark, type FormInstance } from 'antd';
import {
  buildWatermarkContent,
  DEFAULT_WATERMARK_FONT_SIZE,
  DEFAULT_WATERMARK_GAP,
  estimateWatermarkWidth,
} from '@/layouts/watermarkContent';
import { useUserStore } from '@/stores/user';
import { resolveAssetUrl } from '@/utils/assetUrl';
import { watermarkSelection, type UiConfigFormValues } from './uiConfigDraft';

/** 只观察当前表单，在保存前不修改工作台标题、品牌图和全局水印。 */
export function UiConfigPreview({ form }: { form: FormInstance<UiConfigFormValues> }) {
  const values = Form.useWatch((draft) => draft, form);
  const user = useUserStore((state) => state.userInfo);
  if (!values) return null;
  const systemName = values.systemName?.trim() || 'Smart Manage';
  const title = values.pageTitle?.trim() || systemName;
  const loginTitle = systemName.includes('登录') ? systemName : `${systemName} 账号登录`;
  const content = buildWatermarkContent(
    {
      watermarkEnabled: values.watermarkEnabled,
      watermarkContent: values.watermarkContent,
      ...watermarkSelection(values.watermarkFields),
    },
    user,
  );
  const fontSize = values.watermarkFontSize ?? DEFAULT_WATERMARK_FONT_SIZE;
  return (
    <div className="sm-ui-preview">
      <strong>登录页预览</strong>
      <div className="sm-ui-preview-frame">
        <div className="sm-ui-preview-title" title={`${title} - 登录`}>
          {title} - 登录
        </div>
        <div className="sm-ui-preview-login">
          <img
            src={resolveAssetUrl(values.loginBanner, '/default-login-banner.png')}
            alt="登录页宣传图"
          />
          <div>
            <img src={resolveAssetUrl(values.loginLogo, '/logo.svg')} alt="登录页标识" />
            <div className="sm-ui-preview-title" title={loginTitle}>
              {loginTitle}
            </div>
          </div>
        </div>
      </div>
      <strong>工作台预览</strong>
      <div className="sm-ui-preview-frame">
        <div className="sm-ui-preview-title" title={title}>
          {title}
        </div>
        <div className="sm-ui-preview-bar">
          <img src={resolveAssetUrl(values.headerLogo, '/logo.svg')} alt={systemName} />
          <span>首页</span>
        </div>
        <div className="sm-ui-preview-workspace">
          {content.length > 0 ? (
            <Watermark
              className="sm-ui-preview-watermark"
              inherit={false}
              content={content}
              width={estimateWatermarkWidth(content, fontSize)}
              height={Math.max(64, content.length * (fontSize + 8) + 24)}
              font={{ fontSize }}
              gap={[
                values.watermarkGapX ?? DEFAULT_WATERMARK_GAP,
                values.watermarkGapY ?? DEFAULT_WATERMARK_GAP,
              ]}
            />
          ) : (
            <span>{values.watermarkEnabled ? '当前用户没有可显示的水印内容' : '水印已关闭'}</span>
          )}
        </div>
      </div>
      {content.length > 0 && (
        <div className="sm-ui-preview-content" aria-label="当前用户水印内容">
          {content.join('\n')}
        </div>
      )}
    </div>
  );
}
