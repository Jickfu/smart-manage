import { useState } from 'react';
import { ApiError } from '@/api/ApiError';
import { useUserStore } from '@/stores/user';
import { generateUUID } from '@/utils';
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

// 认证、权限、上传大小、CSRF 和参数校验在首次导入登记回执前完成。
const rejectedBeforeReceipt = new Set([100401, 100403, 100413, 100419, 100422]);

// 每次导入独立登记，不同窗口结束核对时只移除自己处理的请求。
function pendingImport(prefix: string): string | undefined {
  try {
    return Object.keys(localStorage)
      .filter((key) => key.startsWith(prefix))
      .map((key) => key.slice(prefix.length))
      .find((id) => /^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i.test(id));
  } catch {
    // 禁止网站存储时仍支持当前页面内的结果核对。
    return undefined;
  }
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

  const userId = useUserStore((state) => state.userInfo?.id);
  // 刷新后只恢复请求标识，浏览器不持久化文件、业务明细和初始密码。
  const storageKey = 'sm:user-import:' + userId + ':';
  const [requestId, setRequestId] = useState<string>();
  const [missing, setMissing] = useState(false);
  const [partial, setPartial] = useState<UserImportResultVO>();
  const [wasOpen, setWasOpen] = useState(false);

  // 列表页长期挂载，只在打开时同步其他窗口的请求。已有原文件或进度时继续核对本次操作。
  if (wasOpen !== open) {
    setWasOpen(open);
    if (open && !importing && !outcome && !partial && !(requestId && file)) {
      const pendingId = pendingImport(storageKey);
      if (pendingId !== requestId) {
        setRequestId(pendingId);
        setFile(undefined);
        setMissing(false);
      }
    }
  }

  const clearReceipt = (id = requestId) => {
    try {
      if (id) localStorage.removeItem(storageKey + id);
    } catch {
      // 站点存储受限时仍须释放当前页面的请求。
    }
    setRequestId(undefined);
    setMissing(false);
    setPartial(undefined);
  };

  const close = () => {
    if (importing) return;
    setFile(undefined);
    setOutcome(undefined);
    setFailedFiles([]);
    clearReceipt();
    onCancel();
  };

  const showResult = async (id: string, result: UserImportResultVO, recovered: boolean) => {
    setFile(undefined);
    setMissing(false);
    if (result.pending) {
      setRequestId(id);
      setPartial(result);
      return;
    }
    // 用户写入已经提交，此后的下载和页面刷新失败均不能重复发起导入。
    const failed = await downloadArtifacts([...result.credentialFiles, result.errorFile]);
    const needsReview =
      recovered || failed.length > 0 || (result.errors.length > 0 && !result.errorFile);
    if (needsReview) {
      setRequestId(id);
      setFailedFiles(failed);
      setOutcome(result);
    } else {
      if (result.warnings.length)
        feedback.warning(
          `导入完成：成功 ${result.success}，失败 ${result.failed}；${result.warnings.join('；')}`,
        );
      else if (result.failed)
        feedback.warning(`导入完成：成功 ${result.success}，失败 ${result.failed}`);
      else feedback.success(`成功导入 ${result.success} 个用户`);
      clearReceipt(id);
      onCancel();
    }
    try {
      await onImported();
    } catch {
      feedback.warning('导入已完成，用户列表刷新失败，请手动刷新');
    }
  };

  const submit = async () => {
    if (!file || importing) return;
    const id = requestId ?? generateUUID();
    setImporting(true);
    try {
      try {
        localStorage.setItem(storageKey + id, '1');
      } catch {
        feedback.warning('当前浏览器无法记住导入请求，请保留本页直至核对完成。');
      }
      const result = await userApi.importUsers(id, file, mode, failurePolicy);
      await showResult(id, result, Boolean(requestId));
    } catch (error) {
      // 请求超时不代表服务端回滚。仅首次请求明确被拒绝时才释放请求号。
      if (
        !requestId &&
        error instanceof ApiError &&
        error.apiCode &&
        rejectedBeforeReceipt.has(error.apiCode)
      ) {
        clearReceipt(id);
        feedback.fromError(error, '用户导入请求未通过校验');
        return;
      }
      setRequestId(id);
      setMissing(false);
      feedback.fromError(error, '未取得导入结果，请查询原请求');
    } finally {
      setImporting(false);
    }
  };

  const queryResult = async () => {
    if (!requestId || importing) return;
    setImporting(true);
    try {
      const result = await userApi.importResult(requestId);
      await showResult(requestId, result, true);
    } catch (error) {
      setMissing(error instanceof ApiError && error.apiCode === 100404 && !partial);
      feedback.fromError(error, '暂时无法取得导入结果，请稍后再查询');
    } finally {
      setImporting(false);
    }
  };

  if (requestId && !outcome) {
    return (
      <AppModal
        open={open}
        title="核对用户导入结果"
        onCancel={onCancel}
        closeDisabled={importing}
        footer={
          <>
            <Button disabled={importing} onClick={onCancel}>
              稍后查询
            </Button>
            {missing && (
              <Button
                disabled={importing}
                onClick={() => {
                  void confirmOperation({
                    type: 'warning',
                    title: '结束结果核对',
                    description:
                      '尚未查到回执，服务端可能仍在处理。结束核对后请先检查用户列表，避免重复导入。',
                    confirmText: '结束核对',
                    onConfirm: close,
                  });
                }}
              >
                结束核对
              </Button>
            )}
            {missing && file && (
              <Button disabled={importing} onClick={submit}>
                重试原请求
              </Button>
            )}
            <Button type="primary" loading={importing} onClick={queryResult}>
              查询导入结果
            </Button>
          </>
        }
      >
        <p>
          {partial
            ? `导入进行中，已提交 ${partial.success} / ${partial.total} 行。请稍后查询，完成后将下载尚未领取的文件。`
            : '尚未取得最终结果。请先查询原请求，不要重新导入文件。'}
        </p>
        <p>导入请求号 {requestId}</p>
      </AppModal>
    );
  }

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
        {outcome.committedRows.length > 0 && (
          <details>
            <summary>已提交 {outcome.committedRows.length} 个批次</summary>
            {outcome.committedRows.map((rows) => (
              <div key={rows}>{rows}</div>
            ))}
          </details>
        )}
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
          更新时整体替换任职，首项为主职。任职列留空会清空全部任职。移除任职将撤销相应手工角色并使原登录失效。负责人按任职顺序填“是”或“否”，以英文分号分隔。负责人留空沿用同组织原值，新任职默认为否。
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
      onSubmit={submit}
    />
  );
};

export default UserImportModal;
