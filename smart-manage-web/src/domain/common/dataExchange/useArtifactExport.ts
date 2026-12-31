import { useMutation } from '@tanstack/react-query';
import { getErrorPresentation } from '@/api/errorPresentation';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import type { FileArtifactReference } from '@/domain/common/fileArtifactApi';
import { downloadFileArtifact } from '@/domain/common/fileArtifactApi';

export const useArtifactExport = <TVariables>(
  exportCommand: (variables: TVariables) => Promise<FileArtifactReference & { warning?: string }>,
  successMessage: string,
) => {
  const feedback = useOperationFeedback();
  // 制品生成与下载分别有结果，传输失败只重试原文件，不重新执行导出。
  const download = useMutation({
    mutationFn: downloadFileArtifact,
    onSuccess: () => feedback.success(successMessage),
    onError: (error) => {
      const result = getErrorPresentation(error, '请稍后重试');
      if (result.suppressed) return;
      const trace = result.traceId ? `（诊断 ID：${result.traceId}）` : '';
      feedback[result.type](`导出文件已生成，下载失败。${result.message}${trace}`);
    },
  });
  const generate = useCommandMutation({
    mutationFn: exportCommand,
    // 新一轮导出即废弃上次的重试入口，避免生成失败后误取之前的文件。
    onMutate: () => download.reset(),
  });
  return {
    // 下载只属于发起这次操作的页面。页面卸载后，不再由旧请求触发下载。
    mutate: (variables: TVariables) =>
      generate.mutate(variables, {
        onSuccess: (artifact) => {
          if (artifact.warning) feedback.warning(artifact.warning);
          download.mutate(artifact);
        },
      }),
    isPending: generate.isPending || download.isPending,
    retryDownload:
      download.isError && !getErrorPresentation(download.error).suppressed
        ? () => download.mutate(download.variables)
        : undefined,
  };
};
