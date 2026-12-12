import { useState } from 'react';
import { Button } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import type { FileArtifactReference } from '@/domain/common/fileArtifactApi';
import DataImportModal from '@/domain/common/dataExchange/DataImportModal';
import { downloadArtifacts, downloadBlob } from '@/domain/common/dataExchange/fileDownload';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { userApi } from './api';
import type { UserImportMode, UserImportResultVO, UserImportTransactionMode } from './types';

interface UserImportModalProps {
  open: boolean;
  onCancel: () => void;
  onImported: () => Promise<void>;
}

const UserImportModal = ({ open, onCancel, onImported }: UserImportModalProps) => {
  const feedback = useOperationFeedback();
  const confirmOperation = useOperationConfirm();
  const [file, setFile] = useState<File>();
  const [mode, setMode] = useState<UserImportMode>('UPSERT');
  const [failurePolicy, setFailurePolicy] = useState<UserImportTransactionMode>('ATOMIC');
  const [importing, setImporting] = useState(false);
  const [outcome, setOutcome] = useState<UserImportResultVO>();
  const [failedFiles, setFailedFiles] = useState<FileArtifactReference[]>([]);

  const close = () => {
    if (importing) return;
    setFile(undefined);
    setOutcome(undefined);
    setFailedFiles([]);
    onCancel();
  };

  if (outcome) {
    const closeResult = () => {
      if (importing) return;
      const pending = failedFiles.filter((file) =>
        outcome.credentialFiles.some((credential) => credential.id === file.id),
      );
      if (!pending.length) return close();
      // 关闭后不再持有本次凭据的下载入口，不能把失败下载当作普通提示直接关闭。
      void confirmOperation({
        type: 'destructive',
        title: '放弃下载初始密码文件',
        description: `还有 ${pending.length} 个初始密码文件下载失败。关闭后无法在此重试，未取得密码的账号需要重置密码。`,
        confirmText: '放弃下载',
        cancelText: '返回结果',
        onConfirm: close,
      });
    };
    return (
      <AppModal
        open={open}
        title="用户导入结果"
        onCancel={closeResult}
        closeDisabled={importing}
        footer={
          <>
            <Button onClick={closeResult} disabled={importing}>
              关闭
            </Button>
            {failedFiles.length > 0 && (
              <Button
                type="primary"
                loading={importing}
                onClick={async () => {
                  setImporting(true);
                  try {
                    const remaining = await downloadArtifacts(failedFiles);
                    setFailedFiles(remaining);
                    if (!remaining.length) feedback.success('结果文件已下载');
                  } finally {
                    setImporting(false);
                  }
                }}
              >
                重试下载
              </Button>
            )}
          </>
        }
      >
        <p>
          导入完成，成功 {outcome.success}，失败 {outcome.failed}。
        </p>
        {outcome.warnings.map((warning) => (
          <p key={warning}>{warning}</p>
        ))}
        {failedFiles.length > 0 && (
          <p>
            以下文件下载失败，请重试下载，无需重新导入。
            {failedFiles.map((item) => item.originalName).join('、')}
          </p>
        )}
        {outcome.errors.map((error) => (
          <div key={error}>{error}</div>
        ))}
      </AppModal>
    );
  }

  return (
    <DataImportModal
      title="导入用户"
      open={open}
      importing={importing}
      file={file}
      mode={mode}
      failurePolicy={failurePolicy}
      modeOptions={[
        { value: 'CREATE_ONLY', label: '添加新用户', description: '账号已存在的数据不会导入。' },
        {
          value: 'UPDATE_ONLY',
          label: '更新已有用户',
          description: '只更新系统中已经存在的账号。',
        },
        { value: 'UPSERT', label: '添加并更新', description: '已有账号更新，不存在的账号新增。' },
      ]}
      failurePolicyOptions={[
        {
          value: 'ATOMIC',
          label: '全部修正后再导入',
          description: '只要有一行错误，本次不写入任何数据。',
        },
        {
          value: 'BATCH',
          label: '先导入正确批次',
          description: '正确批次先写入，失败内容生成错误报告。',
        },
      ]}
      matchRule={
        <>
          系统按<strong>当前登录账号</strong>匹配已有用户。账号改名后请先更新模板中的登录账号。
        </>
      }
      notice={
        <>
          更新时整体替换任职，首项为主职。负责人按任职顺序填“是”或“否”，以英文分号分隔。空项保留同组织原值，新任职默认为否。
          新增用户的初始密码文件仅可下载一次，请立即安全交付。
        </>
      }
      onModeChange={setMode}
      onFailurePolicyChange={setFailurePolicy}
      onFileChange={setFile}
      onDownloadTemplate={async () => {
        try {
          downloadBlob(await userApi.importTemplate(), '用户导入模板.xlsx');
        } catch (error) {
          feedback.fromError(error, '下载用户导入模板失败');
        }
      }}
      onCancel={close}
      onSubmit={async () => {
        if (!file) return;
        setImporting(true);
        try {
          let result: UserImportResultVO;
          try {
            result = await userApi.importUsers(file, mode, failurePolicy);
          } catch (error) {
            feedback.fromError(error, '未获取到导入结果，请核对用户列表');
            return;
          }
          // 服务端已经给出提交结果，后续只处理结果文件，不再保留可重复提交的源文件。
          setFile(undefined);
          const failed = await downloadArtifacts([...result.credentialFiles, result.errorFile]);
          const needsReview = failed.length > 0 || (result.errors.length > 0 && !result.errorFile);
          if (needsReview) {
            setFailedFiles(failed);
            setOutcome(result);
          } else if (result.warnings.length)
            feedback.warning(
              `导入完成：成功 ${result.success}，失败 ${result.failed}；${result.warnings.join('；')}`,
            );
          else if (result.failed)
            feedback.warning(`导入完成：成功 ${result.success}，失败 ${result.failed}`);
          else feedback.success(`成功导入 ${result.success} 个用户`);
          if (!needsReview) onCancel();
          try {
            await onImported();
          } catch {
            feedback.warning('导入已完成，用户列表刷新失败，请手动刷新');
          }
        } finally {
          setImporting(false);
        }
      }}
    />
  );
};

export default UserImportModal;
