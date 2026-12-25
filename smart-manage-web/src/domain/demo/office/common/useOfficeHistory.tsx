import { useState } from 'react';
import { Button, Select } from 'antd';
import { useQuery } from '@tanstack/react-query';
import type { PageComponentProps } from '@/domain/common/page/types';
import { DomainView } from '@/domain/common/registry/DomainView';
import { getDomainView } from '@/domain/common/registry/domainExtensions';
import AppModal from '@/domain/common/component/AppModal';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { workflowStates } from './progress';
import './office.css';

interface Round {
  instanceId: string;
  createTime: string;
  state: string;
}
interface Options {
  props: PageComponentProps;
  detail?: { id: string; currentInstanceId?: string };
  loadRounds: (id: string) => Promise<Round[]>;
  onReturn: () => void;
}

/** 业务列表入口只查本单的轮次，进入扩展页时不获得办理资格。 */
export function useOfficeHistory({ props, detail, loadRounds, onReturn }: Options) {
  const [mode, setMode] = useState<{ instanceId: string; initialMode: 'opinions' | 'workflow' }>();
  const [selecting, setSelecting] = useState(false);
  const rounds = useQuery({
    queryKey: [
      'demo',
      'office',
      props.componentKey,
      'rounds',
      detail?.id,
      detail?.currentInstanceId,
    ],
    queryFn: () => loadRounds(detail!.id),
    enabled: selecting && props.active && !!detail && !!getDomainView('workflow.approval'),
    meta: { errorPresentation: 'local-initial' },
  });
  const open = (initialMode: 'opinions' | 'workflow', instanceId?: string) => {
    if (!instanceId) return;
    setSelecting(false);
    setMode({ instanceId, initialMode });
  };
  const view =
    mode && detail ? (
      <DomainView
        viewKey="workflow.approval"
        key={mode.instanceId}
        active={props.active}
        resourceId={mode.instanceId}
        context={{
          businessId: detail.id,
          // 原单只读回放没有待提交的审批意见，页签关闭保护由仍挂载的业务表单持有。
          businessAuthorized: 'true',
          initialMode: mode.initialMode,
        }}
        onCompleted={onReturn}
        onBack={() => {
          setMode(undefined);
          onReturn();
        }}
      />
    ) : undefined;
  const actions = detail?.currentInstanceId
    ? [
        {
          key: 'workflow',
          label: '查看工作流',
          onClick: () => void open('workflow', detail.currentInstanceId),
        },
        {
          key: 'opinions',
          label: '审批意见',
          onClick: () => void open('opinions', detail.currentInstanceId),
        },
        ...(getDomainView('workflow.approval')
          ? [{ key: 'rounds', label: '审批轮次', onClick: () => setSelecting(true) }]
          : []),
      ]
    : [];
  const dialog = selecting ? (
    <AppModal
      title="选择审批轮次"
      open
      onCancel={() => setSelecting(false)}
      footer={<Button onClick={() => setSelecting(false)}>关闭</Button>}
    >
      {getBlockingQueryError(rounds) ? (
        <Button onClick={() => void rounds.refetch()}>加载失败，重试</Button>
      ) : (
        <Select
          className="sm-office-rounds"
          placeholder="选择审批轮次"
          loading={rounds.isFetching}
          options={rounds.data?.map((round, index, items) => ({
            value: round.instanceId,
            label: `第 ${items.length - index} 轮 · ${workflowStates[round.state] ?? round.state} · ${round.createTime}`,
          }))}
          onChange={(id: string) => void open('opinions', id)}
        />
      )}
    </AppModal>
  ) : null;
  return { view, actions, dialog };
}
