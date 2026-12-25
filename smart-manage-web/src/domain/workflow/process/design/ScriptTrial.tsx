import { useState } from 'react';
import { Alert, Button } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { designApi } from './api';
import { TrialInputs } from './TrialInputs';
import { trialVariables } from './model';
import type { Business, FlowModel, FlowNode } from './types';

interface Props {
  node: FlowNode;
  model: FlowModel;
  business: Business;
  onClose: () => void;
}
export function ScriptTrial({ node, model, business, onClose }: Props) {
  const [samples, setSamples] = useState<Record<string, string>>({});
  const trial = useCommandMutation({
    mutationFn: designApi.tryScript,
    gcTime: 0,
    retry: false,
  });
  return (
    <AppModal
      title={'脚本试算 · ' + node.name}
      open
      width={820}
      bodyMode="fixed"
      closeDisabled={trial.isPending}
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose} disabled={trial.isPending}>
            关闭
          </Button>
          <Button
            type="primary"
            loading={trial.isPending}
            onClick={() =>
              trial.mutate({
                businessType: business.key,
                nodeId: node.id,
                model: JSON.stringify(model),
                variables: trialVariables(business, samples),
              })
            }
          >
            开始试算
          </Button>
        </>
      }
    >
      <div className="sm-wf-fields sm-wf-dialog">
        <p className="sm-wf-hint">
          仅使用只读样例数据执行当前脚本。不会写入流程变量、发起审批或执行任何业务动作。
        </p>
        <TrialInputs
          business={business}
          model={model}
          samples={samples}
          disabled={trial.isPending}
          onChange={(next) => {
            trial.reset();
            setSamples(next);
          }}
        />
        {trial.data && (
          <Alert
            type="success"
            showIcon
            title="脚本返回值"
            description={
              <pre className="sm-wf-trial-result">{trial.data.result || '（空字符串）'}</pre>
            }
          />
        )}
      </div>
    </AppModal>
  );
}
