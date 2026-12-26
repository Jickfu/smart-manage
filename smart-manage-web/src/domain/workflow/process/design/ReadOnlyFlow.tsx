import { useMemo } from 'react';
import { Alert } from 'antd';
import { FlowCanvas } from './FlowCanvas';
import { parseModel } from './model';
import type { Trace } from './types';

export default function ReadOnlyFlow({
  model,
  nodeIds,
  edgeIds,
  currentNodeId,
}: { model: string; currentNodeId?: string } & Partial<Trace>) {
  const graph = useMemo(() => parseModel(model), [model]);
  const trace = useMemo(() => ({ nodeIds, edgeIds }), [nodeIds, edgeIds]);
  if (!graph) return <Alert type="error" title="无法读取流程图，请核对流程版本" showIcon />;
  return (
    <div className="sm-wf-readonly">
      <FlowCanvas key={model} model={graph} trace={trace} currentNodeId={currentNodeId} />
    </div>
  );
}
