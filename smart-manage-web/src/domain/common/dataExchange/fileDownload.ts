import type { FileArtifactReference } from '@/domain/common/fileArtifactApi';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';

export const downloadBlob = (blob: Blob, fileName: string) => {
  const url = URL.createObjectURL(blob);
  const anchor = document.createElement('a');
  anchor.href = url;
  anchor.download = fileName;
  anchor.click();
  window.setTimeout(() => URL.revokeObjectURL(url), 0);
};

export const downloadArtifacts = async (
  artifacts: Array<FileArtifactReference | null | undefined>,
) => {
  const failed: FileArtifactReference[] = [];
  for (const artifact of artifacts) {
    if (!artifact) continue;
    try {
      await downloadFileArtifact(artifact);
    } catch {
      // 某个文件下载失败不阻断其他批次，重试时不能再次消费已成功的一次性凭据。
      failed.push(artifact);
    }
  }
  return failed;
};
