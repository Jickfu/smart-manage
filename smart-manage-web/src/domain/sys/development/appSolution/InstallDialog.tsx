import { useLayoutEffect, useRef } from 'react';
import { Alert, Button, Flex, Spin, Typography, Upload } from 'antd';
import InboxOutlined from '@ant-design/icons/InboxOutlined';
import { useQueryClient } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { generateUUID } from '@/utils';
import { appSolutionApi } from './api';
import { archiveLimit, encodeArchive, preflightIssues } from './archive';
import { refreshInstallation } from './installCache';
import { PlanDetails, ResultDetails } from './PlanDetails';
import type { Plan } from './types';
import { useDesignCatalog } from './useDesignCatalog';
import './appSolution.css';

function installationImpact(plan: Plan) {
  if (plan.previous === plan.release) return '将核对已安装版本并记录执行结果。';
  const affected = plan.items.filter((item) => item.action !== 'KEEP').length;
  // 仅调整方案说明也可发布更高版本，成员全部沿用仍会切换当前安装版本。
  if (!affected) return '将沿用现有资源并升级方案版本，升级后不能直接降级。';
  return '将发布 ' + affected + ' 项资源，并应用预检所列的数据库变更。';
}

export function InstallDialog({
  open,
  onClose,
  canInstall,
}: {
  open: boolean;
  onClose: () => void;
  canInstall: boolean;
}) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const design = useDesignCatalog(open);
  const plan = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    mutationFn: async (file: File) => {
      const content = await encodeArchive(file);
      return { content, result: await appSolutionApi.plan(content) };
    },
  });
  const install = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    retry: false,
    mutationFn: appSolutionApi.install,
    onSuccess: async (run) => {
      // HTTP 成功也可能返回回滚凭证，刷新失败不能把安装结果改报成成功。
      try {
        await refreshInstallation(client, run);
      } catch {
        if (run.status === 'FAILED') feedback.error('安装失败，执行记录刷新失败，请按请求号核对');
        else feedback.warning('方案处理完成，页面数据刷新失败，请手动刷新');
        return;
      }
      if (run.status === 'FAILED') feedback.error(run.message || '安装失败');
      else feedback.success(run.status === 'UNCHANGED' ? '已安装，无需变更' : '方案安装完成');
    },
  });
  const checking = plan.isPending;
  const busy = checking || install.isPending;
  const current = plan.data;
  const run = install.data;
  const planFile = plan.variables;
  const issues = current && design.data ? preflightIssues(current.result, design.data) : [];
  const ready =
    open && canInstall && !run && !busy && !design.error && design.data && !issues.length;
  // 确认框由应用级 Provider 持有，确认前可能已经撤权、卸载或更换了预检结果。
  const activePlan = useRef<typeof current>(undefined);
  useLayoutEffect(() => {
    activePlan.current = ready ? current : undefined;
    return () => {
      activePlan.current = undefined;
    };
  }, [ready, current]);
  const change = current?.result.previous ? '升级' : '安装';
  const action = current?.result.previous === current?.result.release ? '核对版本' : change;
  // 响应丢失时请求有可能已经提交。重试沿用同一请求号、ZIP 和计划，关闭再打开仍可核对。
  const uncertain = install.isError ? install.variables : undefined;
  function reset() {
    plan.reset();
    install.reset();
  }
  function close() {
    if (busy) return;
    if (!uncertain) reset();
    onClose();
  }
  function execute() {
    if (!ready || !current) return;
    const { result, content } = current;
    const request = uncertain ?? { content, planId: result.planId, requestId: generateUUID() };
    return confirm({
      type: 'warning',
      title: uncertain ? '重试原安装请求？' : '确认' + action + '方案？',
      description: (
        <>
          {result.name}（{result.number}） {result.release} · {result.application}
          <div>{installationImpact(result)}</div>
        </>
      ),
      confirmText: uncertain ? '重试' : action,
      onConfirm: async () => {
        if (activePlan.current !== current) {
          feedback.warning('安装条件已变化，请重新核对');
          return;
        }
        await install.mutateAsync(request);
      },
    });
  }
  function renderDetails() {
    if (run) return <ResultDetails data={run} />;
    if (design.error) return <RequestErrorState error={design.error} onRetry={design.refresh} />;
    if (!design.data || !current) return <Spin />;
    return <PlanDetails plan={current.result} issues={issues} catalog={design.data} />;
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
      </Upload.Dragger>
    );
  }
  function renderProgress() {
    if ((!uncertain && !install.isPending) || !install.variables) return null;
    return (
      <Alert
        showIcon
        type={uncertain ? 'warning' : 'info'}
        title={
          uncertain ? '未取得执行结果，请先在执行记录中按请求号核对。' : '正在执行，请勿关闭页面。'
        }
        description={<Typography.Text copyable>{install.variables.requestId}</Typography.Text>}
      />
    );
  }
  const failed = run?.status === 'FAILED';
  const prompt = current ? '安装预检' : '导入方案包';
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
            {run || uncertain ? '关闭' : '取消'}
          </Button>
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
          {current && canInstall && !run && (
            <Button
              type="primary"
              disabled={!ready}
              loading={install.isPending}
              onClick={() => void execute()}
            >
              {uncertain ? '重试原请求' : action}
            </Button>
          )}
        </>
      }
    >
      {current ? (
        <div className="sm-solution-plan">
          <Flex vertical gap="small">
            {renderProgress()}
            {renderDetails()}
          </Flex>
        </div>
      ) : (
        renderUpload()
      )}
    </AppModal>
  );
}
