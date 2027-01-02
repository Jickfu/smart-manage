import { useState } from 'react';
import ConflictEditor from './ConflictEditor';
import type { Repair } from './ConflictDetails';
import { Alert, Button, Flex, Spin, Upload } from 'antd';
import InboxOutlined from '@ant-design/icons/InboxOutlined';
import { backfillIssue } from '../delivery/evolution';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { appSolutionApi } from './api';
import { InstallationActions } from './InstallationActions';
import { archiveLimit, encodeArchive, preflightIssues } from './archive';
import { useInstallation } from './useInstallation';
import { PlanDetails, ResultDetails } from './PlanDetails';
import type { ReviewSource } from './review/types';
import { useDesignCatalog } from './useDesignCatalog';

export function InstallDialog({
  appNumber,
  fromApplication,
  open,
  onClose,
  canInstall,
  onReview,
}: {
  appNumber: string;
  fromApplication?: string;
  open: boolean;
  onClose: () => void;
  canInstall: boolean;
  onReview?: (source: ReviewSource) => void;
}) {
  const [repair, setRepair] = useState<Repair>();
  const feedback = useOperationFeedback();
  const design = useDesignCatalog(open);
  const plan = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    mutationFn: async (file: File) => {
      const content = await encodeArchive(file);
      return { content, fromApplication, result: await appSolutionApi.plan(content) };
    },
  });
  const current = plan.data;
  const planFile = plan.variables;
  const readOnly = current?.result.readOnly;
  const canReview =
    !!onReview &&
    !!current &&
    current.result.previous !== current.result.release &&
    current.result.items.some((item) => item.kind === 'FLOW');
  const directMode = canInstall ? 'install' : 'preview';
  const issues = current && design.data ? preflightIssues(current.result, design.data) : [];
  const permissionIssue =
    current && !readOnly && canInstall && backfillIssue(current.result.items, design.backfill);
  if (permissionIssue) issues.push(permissionIssue);
  const eligible =
    open &&
    canInstall &&
    !readOnly &&
    !!current?.result.planId &&
    !plan.isPending &&
    !design.error &&
    !!design.data &&
    !issues.length;
  const install = useInstallation(appSolutionApi.install, eligible ? current : undefined);
  const { uncertain, run, ready } = install;
  const checking = plan.isPending;
  const busy = checking || install.pending;
  const change = current?.result.previous ? '升级' : '安装';
  const action = current?.result.previous === current?.result.release ? '核对版本' : change;
  function reset() {
    setRepair(undefined);
    plan.reset();
    install.reset();
  }
  function close() {
    if (busy) return;
    if (!uncertain) reset();
    onClose();
  }
  function renderDetails() {
    if (run) return <ResultDetails data={run} />;
    if (design.error) return <RequestErrorState error={design.error} onRetry={design.refresh} />;
    if (!design.data || !current) return <Spin />;
    return (
      <PlanDetails
        controls={{ appNumber, onRepair: setRepair }}
        mode={canReview ? 'review' : directMode}
        plan={current.result}
        issues={issues}
        catalog={design.data}
      />
    );
  }
  function renderUpload() {
    return (
      <Upload.Dragger
        accept=".zip"
        multiple={false}
        showUploadList={false}
        disabled={busy}
        beforeUpload={(file) => {
          if (!file.name.toLowerCase().endsWith('.zip') || !file.size || file.size > archiveLimit)
            feedback.warning('请选择不超过 2 MiB 的非空 ZIP 方案包');
          else plan.mutate(file);
          return false;
        }}
      >
        {checking ? (
          <Spin />
        ) : (
          <p className="ant-upload-drag-icon">
            <InboxOutlined />
          </p>
        )}
        <p className="ant-upload-text">
          {checking ? '正在预检 ' + planFile?.name : '点击或拖入 ZIP 方案包'}
        </p>
        <p className="ant-upload-hint">
          最大 2 MiB，仅选择可信来源的方案包。上传后先预检，不会直接安装。
        </p>
        {fromApplication && (
          <p className="ant-upload-hint">从 {fromApplication} 打开，安装目标以方案包为准。</p>
        )}
      </Upload.Dragger>
    );
  }
  if (open && repair && current)
    return (
      <ConflictEditor
        application={current.result.application}
        appNumber={appNumber}
        repair={repair}
        onClose={() => setRepair(undefined)}
      />
    );
  const failed = run?.status === 'FAILED';
  const prompt = current ? '方案预检' : '导入方案包';
  return (
    <AppModal
      open={open}
      title={run ? '方案执行结果' : prompt}
      width={current ? 980 : 620}
      bodyMode={current ? 'fixed' : 'scroll'}
      closeDisabled={busy}
      onCancel={close}
      footer={
        <>
          <Button disabled={busy} onClick={close}>
            {run || uncertain || readOnly ? '关闭' : '取消'}
          </Button>
          {run && <InstallationActions appNumber={appNumber} data={run} onNavigate={close} />}
          {current && !uncertain && !run && (
            <Button disabled={busy} onClick={reset}>
              重新选包
            </Button>
          )}
          {planFile && current && (!run || failed) && (
            <Button
              disabled={busy}
              onClick={() => {
                install.reset();
                plan.mutate(planFile);
              }}
            >
              {uncertain ? '已核对记录，重新预检' : '重新预检'}
            </Button>
          )}
          {current && readOnly && canReview && onReview && (
            <Button
              type="primary"
              disabled={busy || !design.data || !!design.error}
              onClick={() => {
                onReview({ content: current.content, digest: current.result.digest });
                close();
              }}
            >
              环境映射与审核
            </Button>
          )}
          {current && canInstall && !readOnly && !run && (
            <Button
              type="primary"
              disabled={!ready}
              loading={install.pending}
              onClick={() =>
                install.execute(action, current.result, (requestId) => ({
                  content: current.content,
                  planId: current.result.planId,
                  ...(current.result.directory?.create ? { createApplication: true } : {}),
                  requestId,
                }))
              }
            >
              {uncertain ? '重试原请求' : action}
            </Button>
          )}
        </>
      }
    >
      {current ? (
        <div className="sm-app-modal-content">
          <Flex vertical gap="small">
            {install.progress}
            {!run &&
              current.fromApplication &&
              current.fromApplication !== current.result.application && (
                <Alert
                  showIcon
                  type="warning"
                  title={
                    '安装目标为 ' +
                    current.result.application +
                    '，与工作台选择的 ' +
                    current.fromApplication +
                    ' 不同'
                  }
                />
              )}
            {renderDetails()}
          </Flex>
        </div>
      ) : (
        renderUpload()
      )}
    </AppModal>
  );
}
