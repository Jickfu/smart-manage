import { useLayoutEffect, useRef, type ReactNode } from 'react';
import { Alert, Typography } from 'antd';
import { useQueryClient } from '@tanstack/react-query';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { generateUUID } from '@/utils';
import { changeSummary } from '../delivery/evolution';
import { isDeliveryRejected } from '../delivery/rejected';
import { refreshInstallation } from './installCache';
import type { Plan, Run } from './types';

function installationImpact(plan: Plan) {
  if (plan.previous === plan.release) return '将核对已安装版本并记录执行结果。';
  const affected = plan.items.filter((item) => item.action !== 'KEEP').length;
  // 仅调整方案说明也可发布更高版本，成员全部沿用仍会切换当前安装版本。
  if (!affected) return '将沿用现有资源并升级方案版本，升级后不能直接降级。';
  return '将发布 ' + affected + ' 项资源，并应用预检所列的数据库变更。';
}

/** 普通安装和审批切换共享确认、原请求重试与执行记录反馈。 */
export function useInstallation<Request extends { requestId: string }>(
  mutationFn: (request: Request) => Promise<Run>,
  target: object | undefined,
  previousRequest?: Request,
) {
  const client = useQueryClient();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const install = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    retry: false,
    mutationFn,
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
      else
        feedback.success(
          run.status === 'UNCHANGED' ? '已安装，无需变更' : run.message || '方案安装完成',
        );
    },
  });
  const ready = !!target && !install.isPending && !install.data;
  // 确认框由应用级 Provider 持有，确认前可能已经撤权、卸载或更换了预检结果。
  const active = useRef<object | undefined>(undefined);
  useLayoutEffect(() => {
    active.current = ready ? target : undefined;
    return () => {
      active.current = undefined;
    };
  }, [ready, target]);
  const uncertain =
    install.isError && !isDeliveryRejected(install.error)
      ? install.variables
      : install.isIdle
        ? previousRequest
        : undefined;
  function execute(
    action: string,
    plan: Plan,
    createRequest: (requestId: string) => Request,
    details?: ReactNode,
  ) {
    if (!ready) return;
    // 响应丢失时请求可能已经提交。核对记录前只允许原命令重试。
    const request = uncertain ?? createRequest(generateUUID());
    const summary = changeSummary(plan.items);
    void confirm({
      type: 'warning',
      title: uncertain ? '重试原安装请求？' : '确认' + action + '方案？',
      description: (
        <>
          {plan.name}（{plan.number}） {plan.release} · {plan.application}
          <div>{installationImpact(plan)}</div>
          {summary && <div>请确认已核对{summary}。</div>}
          {plan.directory?.create && (
            <div>
              {plan.directory.activate
                ? '将同时创建并上线应用，切换审批后按目标环境授权开放。'
                : '将同时创建应用，安装完成后保持未上线。'}
            </div>
          )}
          {plan.directory && !plan.directory.create && plan.previous !== plan.release && (
            <div>将应用已核对的目录变化，保留现场偏好与角色授权。</div>
          )}
          {details}
        </>
      ),
      confirmText: uncertain
        ? '重试'
        : plan.directory?.create
          ? plan.directory.activate
            ? '创建、安装并上线'
            : '创建并安装'
          : action,
      onConfirm: async () => {
        if (active.current !== target) {
          feedback.warning('安装条件已变化，请重新核对');
          return;
        }
        await install.mutateAsync(request);
      },
    });
  }
  const request = install.isPending ? install.variables : uncertain;
  const progress = request && (
    <Alert
      showIcon
      type={uncertain ? 'warning' : 'info'}
      title={
        uncertain ? '未取得执行结果，请先在执行记录中按请求号核对。' : '正在执行，请勿关闭页面。'
      }
      description={<Typography.Text copyable>{request.requestId}</Typography.Text>}
    />
  );
  return {
    ready,
    execute,
    uncertain,
    progress,
    run: install.data,
    pending: install.isPending,
    reset: install.reset,
  };
}
