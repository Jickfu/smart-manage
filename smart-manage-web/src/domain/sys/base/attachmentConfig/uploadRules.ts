import type { AttachmentConfigSaveForm } from './types';

export type RuleName = 'allowedExtensions' | 'allowedMimeTypes';

// 快捷添加只补齐所选类型需要的两组规则，不覆盖其他自定义规则。
export const uploadPresets = [
  { label: 'PDF 文档', allowedExtensions: ['pdf'], allowedMimeTypes: ['application/pdf'] },
  {
    label: '常用图片',
    allowedExtensions: ['jpg', 'jpeg', 'png', 'gif', 'webp'],
    allowedMimeTypes: ['image/jpeg', 'image/png', 'image/gif', 'image/webp'],
  },
  {
    label: 'Office 文档',
    allowedExtensions: ['doc', 'docx', 'xls', 'xlsx', 'ppt', 'pptx'],
    allowedMimeTypes: [
      'application/msword',
      'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
      'application/vnd.ms-excel',
      'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      'application/vnd.ms-powerpoint',
      'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    ],
  },
  { label: '纯文本', allowedExtensions: ['txt'], allowedMimeTypes: ['text/plain'] },
];

export function normalizeRule(value?: string) {
  return value?.trim().toLowerCase() ?? '';
}

export function addUploadPreset(
  rules: Pick<AttachmentConfigSaveForm, RuleName>,
  preset: (typeof uploadPresets)[number],
) {
  const append = (name: RuleName) => {
    const existing = new Set(rules[name].map(normalizeRule));
    return preset[name].filter((value) => !existing.has(value));
  };
  const extensions = append('allowedExtensions');
  const mimeTypes = append('allowedMimeTypes');
  if (!extensions.length && !mimeTypes.length) return;
  return {
    allowedExtensions: [...rules.allowedExtensions, ...extensions],
    allowedMimeTypes: [...rules.allowedMimeTypes, ...mimeTypes],
  };
}

export function ruleIssue(name: RuleName, value: string | undefined, values: string[]) {
  const normalized = normalizeRule(value);
  const extension = name === 'allowedExtensions';
  const label = extension ? '扩展名' : 'MIME 类型';
  if (!normalized) return label + '不能为空';
  if (extension && !/^[a-z0-9]{1,16}$/.test(normalized)) return '请输入 1～16 位字母或数字，不带点';
  if (!extension && (normalized.length > 200 || !/^[a-z0-9.+-]+\/[a-z0-9.+-]+$/.test(normalized))) {
    return '请输入有效的 MIME 类型，最多 200 个字符';
  }
  const first = values.findIndex((item) => normalizeRule(item) === normalized);
  if (values.some((item, index) => index !== first && normalizeRule(item) === normalized))
    return label + '重复';
}
