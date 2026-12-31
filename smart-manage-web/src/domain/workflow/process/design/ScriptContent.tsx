import { lazy, Suspense, useState } from 'react';
import { Button, ConfigProvider } from 'antd';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { ScriptReference } from './ScriptReference';
import { ScriptTrial } from './ScriptTrial';
import type { Business, FlowModel, FlowNode } from './types';

// 仅复用代码编辑器，不引入运维控制台的服务访问或脚本执行能力。
const ScriptEditor = lazy(() => import('@/domain/common/component/script/ScriptEditor'));

interface Props {
  node: FlowNode;
  update: (next: Partial<FlowNode>) => void;
  model: FlowModel;
  business?: Business;
  disabled: boolean;
}

export function ScriptContent({ node, update, model, business, disabled }: Props) {
  const administrator = useUserStore(selectIsAdministrator);
  const [dialog, setDialog] = useState<'reference' | 'trial'>();
  if (dialog && (!administrator || (dialog === 'trial' && disabled))) setDialog(undefined);
  if (!administrator) return <p className="sm-wf-hint">仅管理员可查看受限脚本内容。</p>;
  return (
    <>
      <div className="sm-wf-script-actions">
        <Button type="link" disabled={false} onClick={() => setDialog('reference')}>
          脚本参考
        </Button>
        {!disabled && (
          <Button
            type="link"
            disabled={!node.script?.trim() || !business}
            onClick={() => setDialog('trial')}
          >
            脚本试算
          </Button>
        )}
      </div>
      <Suspense fallback="正在加载编辑器">
        <ScriptEditor
          className="sm-wf-script-content"
          key={String(disabled)}
          value={node.script}
          disabled={disabled}
          onChange={(script) => {
            if (script !== node.script) update({ script });
          }}
        />
      </Suspense>
      {dialog === 'reference' && (
        <ConfigProvider componentDisabled={false}>
          <ScriptReference
            node={node}
            model={model}
            business={business}
            onClose={() => setDialog(undefined)}
          />
        </ConfigProvider>
      )}
      {dialog === 'trial' && business && !disabled && (
        <ScriptTrial
          node={node}
          model={model}
          business={business}
          onClose={() => setDialog(undefined)}
        />
      )}
    </>
  );
}
