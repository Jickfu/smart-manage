import type { FileConfigDetail, FileConfigSaveForm } from './types';

// 按当前类型构造草稿，避免将切换前尚留在表单里的凭据交给其他类型的测试。
export function storageDraft(values: FileConfigSaveForm) {
  if (values.storageType === 'FTP') {
    const { ftpHost, ftpPort, ftpUsername, ftpPassword, ftpDir, ftpPassiveMode } = values;
    return {
      ftpHost,
      ftpPort,
      ftpUsername,
      ftpPassword: ftpPassword?.trim() ? ftpPassword : undefined,
      ftpDir,
      ftpPassiveMode,
    };
  }
  if (values.storageType === 'S3') {
    const { s3Endpoint, s3Region, s3Bucket, s3AccessKey, s3SecretKey, s3PathStyle } = values;
    return {
      s3Endpoint,
      s3Region,
      s3Bucket,
      s3AccessKey,
      s3SecretKey: s3SecretKey?.trim() ? s3SecretKey : undefined,
      s3PathStyle,
    };
  }
  return { localDir: values.localDir };
}

export function activeLocation(config: FileConfigDetail) {
  if (!config.id) return '尚未配置存储';
  if (config.storageType === 'FTP') {
    return `FTP · ${config.ftpHost}:${config.ftpPort ?? 21} · ${config.ftpDir || '登录目录'}`;
  }
  if (config.storageType === 'S3') {
    return `S3 / MinIO · ${config.s3Endpoint} · ${config.s3Bucket}`;
  }
  return `本地存储 · ${config.localDir}`;
}

export function isValidS3Endpoint(value: string) {
  if (!/^https?:\/\//i.test(value) || /[\s?#]/.test(value)) return false;
  try {
    const url = new URL(value);
    return Boolean(url.hostname) && !url.username && !url.password && url.port !== '0';
  } catch {
    return false;
  }
}

export function locksFtpAccount(config?: FileConfigDetail) {
  return Boolean(
    config?.locationLocked && config.storageType === 'FTP' && !/^[\\/]/.test(config.ftpDir ?? ''),
  );
}

// 保留检测其他位置的能力，保存时以后端加锁后的检查为准。
export function changesLockedLocation(
  config: FileConfigDetail | undefined,
  draft: FileConfigSaveForm,
) {
  if (!config?.locationLocked || !draft.storageType) return false;
  if (config.storageType !== draft.storageType) return true;
  if (draft.storageType === 'FTP') {
    const directory = (value?: string) => (value?.trim() ? value.replaceAll('\\', '/') : '');
    return (
      config.ftpHost !== draft.ftpHost ||
      (config.ftpPort ?? 21) !== (draft.ftpPort ?? 21) ||
      directory(config.ftpDir) !== directory(draft.ftpDir) ||
      (locksFtpAccount(config) && config.ftpUsername !== draft.ftpUsername)
    );
  }
  if (draft.storageType === 'S3')
    return config.s3Bucket !== draft.s3Bucket || config.s3Endpoint !== draft.s3Endpoint;
  return config.localDir !== draft.localDir;
}
