import { downloadBlob } from '@/domain/common/dataExchange/fileDownload';

export const designFileLimit = 2 * 1024 * 1024;

/** 选择器按 UTF-8 字节数限量。缩进使文件超限时优先保留定义，避免导出后无法再次载入。 */
export function designFileBlob(content: string) {
  const options = { type: 'application/json' };
  const formatted = new Blob([content], options);
  if (formatted.size <= designFileLimit) return formatted;
  const compact = new Blob([JSON.stringify(JSON.parse(content))], options);
  return compact.size <= designFileLimit ? compact : undefined;
}

export function downloadDesignFile(content: string, name: string, warn: (message: string) => void) {
  const file = designFileBlob(content);
  if (file) downloadBlob(file, name);
  else warn('设计文件超过 2 MB，无法重新导入，请精简配置后再导出');
}
