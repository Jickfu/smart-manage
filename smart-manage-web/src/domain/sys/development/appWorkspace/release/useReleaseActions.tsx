import { useEffect, useEffectEvent, useLayoutEffect, useRef } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { isDeliveryRejected } from '../../delivery/rejected';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { generateUUID } from '@/utils';
import { refreshResources } from '../../delivery/refreshResources';
import { changeSummary } from '../../delivery/evolution';
import { releaseApi, type releaseKeys } from './api';
import { identity, type ResourceOption } from './planning';
import type { PlanDetail } from './types';

export function useReleaseActions(
  keys: ReturnType<typeof releaseKeys>,
  options: ResourceOption[],
  plan: PlanDetail | undefined,
  executable: boolean,
  staleMappings: boolean,
) {
  const client = useQueryClient();
  const feedback = useOperationFeedback();
  const confirm = useOperationConfirm();
  // 命令回显以返回的计划为准，列表刷新失败不改变已经提交的业务结果。
  async function accept(plan: PlanDetail) {
    const key = keys.detail(plan.id);
    await client.cancelQueries({ queryKey: key });
    // 原请求重放会返回当时的回执。若另一会话已重检或保存，不能把当前详情降回旧版。
    client.setQueryData<PlanDetail>(key, (current) =>
      current && current.version > plan.version ? current : plan,
    );
  }
  const check = useCommandMutation({
    mutationFn: releaseApi.check,
    onSuccess: async (result) => {
      await accept(result);
      if (result.issues.length) feedback.warning('预检未通过，请核对计划中的问题');
      else feedback.success('预检通过，请确认变更后执行');
      await refreshEditQueries(client, [keys.lists]);
    },
  });
  function refreshReceipt(result: PlanDetail) {
    if (result.status !== 'SUCCESS') return refreshEditQueries(client, [keys.lists]);
    const masters = new Set(options.filter((item) => item.master).map(identity));
    return refreshResources(
      client,
      result.items.map((item) => ({
        key: item.targetKey,
        kind: item.kind,
        objectKind: masters.has(identity(item)) ? 'MASTER_DATA' : undefined,
      })),
    );
  }
  const execute = useCommandMutation({
    gcTime: 0,
    networkMode: 'always',
    retry: false,
    mutationFn: releaseApi.execute,
    onSuccess: async (result) => {
      await accept(result);
      if (result.status === 'SUCCESS') feedback.success(result.message || '计划已执行');
      else feedback.error(result.message || '执行失败，请核对回执');
      await refreshReceipt(result);
    },
  });
  const busy = check.isPending || execute.isPending;
  const previous =
    execute.isError && !isDeliveryRejected(execute.error) ? execute.variables : undefined;
  const uncertain =
    // 刷新或切换页签只暂停执行，不解除原请求锁定。查到新版计划后才恢复编辑。
    previous && previous.id === plan?.id && previous.version === plan.version
      ? previous
      : undefined;
  // 实体变更须重检，但不能阻断原请求重放取回回执。
  const target = busy || !executable || (staleMappings && !uncertain) ? undefined : plan;
  const active = useRef<PlanDetail | undefined>(undefined);
  // 确认框可能长于当前编辑页的生命周期。禁止在已换版、撤权、页签切换后执行旧请求。
  useLayoutEffect(() => {
    active.current = target;
    return () => {
      active.current = undefined;
    };
  }, [target]);
  // 执行响应丢失时，刷新计划也能取回回执。先解除原请求，再按正常回执更新工作台及运行时缓存。
  const recover = useEffectEvent(async (result: PlanDetail) => {
    execute.reset();
    try {
      await refreshReceipt(result);
    } catch {
      feedback.warning('已取得执行回执，但页面数据刷新失败，请手动刷新');
    }
  });
  useEffect(() => {
    if (!previous || plan?.id !== previous.id || plan.version <= previous.version) return;
    if (plan.status === 'SUCCESS' || plan.status === 'FAILED') void recover(plan);
  }, [plan, previous]);
  function run() {
    if (!target) return;
    const copy = target.mode === 'COPY';
    const action = copy ? '执行复制' : '执行发布';
    const summary = changeSummary(target.steps);
    const request = uncertain ?? {
      id: target.id,
      version: target.version,
      requestId: generateUUID(),
    };
    void confirm({
      type: 'warning',
      title: uncertain ? '重试原执行请求？' : '确认' + action + '？',
      description: (
        <>
          <div>
            {target.name}（{target.target}），共 {target.items.length} 项资源。
          </div>
          {summary && <div>请确认已核对{summary}。</div>}
          <div>
            {copy
              ? '将在新应用中创建映射后的资源，业务数据和角色授权不随应用复制。'
              : '将按预检范围更新当前应用的发布版本，请核对依赖和版本变化。'}
          </div>
        </>
      ),
      confirmText: uncertain ? '重试' : action,
      onConfirm: async () => {
        if (active.current !== target) {
          feedback.warning('执行条件已变化，请重新核对');
          return;
        }
        await execute.mutateAsync(request);
      },
    });
  }
  return { busy, check: check.mutate, run, ready: !!target, uncertain, accept };
}
