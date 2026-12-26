import { expect, it } from 'vitest';
import { addUploadPreset, ruleIssue, uploadPresets } from './uploadRules';

it('快捷添加同时补齐两组白名单，忽略大小写并保留已有配置', () => {
  const original = { allowedExtensions: ['custom', ' PDF '], allowedMimeTypes: ['text/plain'] };
  const pdf = uploadPresets[0]!;
  const next = addUploadPreset(original, pdf)!;
  expect(next.allowedExtensions).toEqual(original.allowedExtensions);
  expect(next.allowedMimeTypes).toEqual(['text/plain', 'application/pdf']);
  expect(addUploadPreset(next, pdf)).toBeUndefined();
  expect(original.allowedMimeTypes).toEqual(['text/plain']);
});

it('按规范化后内容校验重复、类型格式与长度', () => {
  expect(ruleIssue('allowedExtensions', 'Pdf', [' PDF', 'Pdf'])).toContain('重复');
  expect(ruleIssue('allowedExtensions', 'a'.repeat(16), [])).toBeUndefined();
  expect(ruleIssue('allowedExtensions', 'a'.repeat(17), [])).toBeTruthy();
  expect(ruleIssue('allowedExtensions', '.txt', [])).toBeTruthy();
  expect(ruleIssue('allowedMimeTypes', 'image', [])).toBeTruthy();
  expect(ruleIssue('allowedMimeTypes', 'a/' + 'x'.repeat(199), [])).toBeTruthy();
  expect(ruleIssue('allowedMimeTypes', ' image/PNG ', ['image/PNG'])).toBeUndefined();
});
