import { Suspense, lazy } from 'react';
import { Spin } from 'antd';
import type { InstanceDetail } from './types';
import './runtime.css';

const ReadOnlyFlow = lazy(() => import('@/domain/workflow/process/design/ReadOnlyFlow'));

/** 始终以本轮冻结的模型和真实事件回放，不能读取当前生效版本代替。 */
export default function RuntimeGraph({ detail }: { detail: InstanceDetail }) {
  return (
    <div className="sm-workflow-runtime-graph">
      <Suspense fallback={<Spin />}>
        <ReadOnlyFlow
          model={detail.model}
          nodeIds={detail.logs.flatMap((log) => (log.nodeId ? [log.nodeId] : []))}
          edgeIds={detail.logs.flatMap((log) => (log.edgeId ? [log.edgeId] : []))}
          currentNodeId={detail.status === 'ENDED' ? undefined : detail.currentNodeId}
        />
      </Suspense>
    </div>
  );
}
