import request from '@/api/request';
import type { Result } from '@/types/api';
import type { FileConfigDetail, FileConfigSaveForm } from './types';

export const fileConfigApi = {
  singleton: () =>
    request
      .get<Result<FileConfigDetail>>('/sys/base/file-config/singleton')
      .then((response) => response.data.data),
  save: (form: FileConfigSaveForm) =>
    request
      .post<Result<string>>('/sys/base/file-config/save', form)
      .then((response) => response.data.data),
  testLocal: (form: Pick<FileConfigSaveForm, 'localDir'>) =>
    request
      .post<Result<string>>('/sys/base/file-config/test-local', form)
      .then((response) => response.data.data),
  testFtp: (
    form: Pick<
      FileConfigSaveForm,
      'ftpHost' | 'ftpPort' | 'ftpUsername' | 'ftpPassword' | 'ftpDir' | 'ftpPassiveMode'
    >,
  ) =>
    request
      .post<Result<string>>('/sys/base/file-config/test-ftp', form)
      .then((response) => response.data.data),
  testS3: (
    form: Pick<
      FileConfigSaveForm,
      's3Endpoint' | 's3Region' | 's3Bucket' | 's3AccessKey' | 's3SecretKey' | 's3PathStyle'
    >,
  ) =>
    request
      .post<Result<string>>('/sys/base/file-config/test-s3', form)
      .then((response) => response.data.data),
};
