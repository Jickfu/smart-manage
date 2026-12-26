export type WatermarkField = 'NAME' | 'PHONE' | 'EMAIL' | 'NUMBER' | 'ROOT_ORG';

export interface UiConfigFormValues {
  pageTitle: string;
  systemName: string;
  loginBannerAttachmentId: string | null;
  loginBanner: string | null;
  loginLogoAttachmentId: string | null;
  loginLogo: string | null;
  headerLogoAttachmentId: string | null;
  headerLogo: string | null;
  watermarkEnabled: boolean;
  watermarkContent: string;
  watermarkFields: WatermarkField[];
  watermarkGapX: number;
  watermarkGapY: number;
  watermarkFontSize: number;
}

/** 保存与预览使用相同的水印字段选择，空选择不自动补入个人信息。 */
export function watermarkSelection(fields: WatermarkField[] = []) {
  return {
    watermarkShowName: fields.includes('NAME'),
    watermarkShowPhone: fields.includes('PHONE'),
    watermarkShowEmail: fields.includes('EMAIL'),
    watermarkShowNumber: fields.includes('NUMBER'),
    watermarkShowRootOrg: fields.includes('ROOT_ORG'),
  };
}
