import { expect, it } from 'vitest';
import {
  activeLocation,
  changesLockedLocation,
  locksFtpAccount,
  isValidS3Endpoint,
  storageDraft,
} from './storageDraft';
import type { FileConfigSaveForm } from './types';

const form: FileConfigSaveForm = {
  storageType: 'FTP',
  localDir: './files',
  ftpHost: 'example.invalid',
  ftpPort: 2121,
  ftpUsername: 'demo',
  ftpPassword: ' keep spaces ',
  s3Endpoint: 'https://example.invalid',
  s3SecretKey: ' keep other spaces ',
};

it('只提交当前存储类型的草稿，保留有效凭据首尾空格', () => {
  const ftp = storageDraft(form);
  expect(ftp).toMatchObject({ ftpPort: 2121, ftpPassword: ' keep spaces ' });
  expect(ftp).not.toHaveProperty('s3SecretKey');
  const s3 = storageDraft({ ...form, storageType: 'S3' });
  expect(s3).toMatchObject({ s3SecretKey: ' keep other spaces ' });
  expect(s3).not.toHaveProperty('ftpPassword');
  expect(storageDraft({ ...form, storageType: 'LOCAL' })).toEqual({ localDir: './files' });
});

it('空白凭据不覆盖已保存的值', () => {
  expect(storageDraft({ ...form, ftpPassword: ' ' }).ftpPassword).toBeUndefined();
  expect(storageDraft({ ...form, storageType: 'S3', s3SecretKey: '' }).s3SecretKey).toBeUndefined();
});

it('生效位置显示 FTP 端口且不展示凭据', () => {
  expect(
    activeLocation({
      id: '1',
      storageType: 'FTP',
      ftpHost: 'example.invalid',
      ftpPort: 2121,
      ftpDir: '/data',
      ftpPasswordConfigured: true,
      s3SecretKeyConfigured: false,
      locationLocked: true,
    }),
  ).toBe('FTP · example.invalid:2121 · /data');
});

it('S3 地址必须完整，不能携带凭据、查询参数或片段', () => {
  expect(isValidS3Endpoint('http://127.0.0.1:9000')).toBe(true);
  expect(isValidS3Endpoint('https://example.invalid')).toBe(true);
  for (const endpoint of [
    'bad host',
    'ftp://example.invalid',
    'https://example.invalid:77777',
    'https://user@example.invalid',
    'https://example.invalid#test',
    'https://example.invalid?q=1',
  ]) {
    expect(isValidS3Endpoint(endpoint)).toBe(false);
  }
});

it('存量文件锁定 FTP 端口和相对路径的登录账号，绝对路径可切换账号', () => {
  for (const ftpDir of [undefined, '', 'files', 'sub/files', '/files']) {
    const active = {
      ...form,
      storageType: 'FTP' as const,
      ftpDir,
      locationLocked: true,
      ftpPasswordConfigured: true,
      s3SecretKeyConfigured: false,
    };
    const relative = ftpDir !== '/files';
    expect(locksFtpAccount(active)).toBe(relative);
    expect(changesLockedLocation(active, { ...active, ftpUsername: 'different' })).toBe(relative);
    expect(changesLockedLocation(active, { ...active, ftpPort: 21 })).toBe(true);
    expect(changesLockedLocation(active, { ...active, ftpPassword: 'changed' })).toBe(false);
    expect(
      changesLockedLocation(
        { ...active, locationLocked: false },
        { ...active, ftpUsername: 'different' },
      ),
    ).toBe(false);
  }
});
