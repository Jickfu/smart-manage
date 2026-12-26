export interface AttachmentConfigDetail {
  id: string;
  version: number;
  maxUploadBytes: string;
  allowedExtensions: string[];
  allowedMimeTypes: string[];
  tempExpireHours: number;
}

export type AttachmentConfigSaveForm = Omit<AttachmentConfigDetail, 'maxUploadBytes'> & {
  maxUploadBytes: number;
};
