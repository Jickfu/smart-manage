import { lazy, Suspense } from 'react';
import { Alert, Checkbox, Collapse, Flex, Spin } from 'antd';
import { useReviewEditor } from '@/domain/sys/development/appSolution/review/reviewContext';
import type { Flow } from '@/domain/sys/development/appSolution/review/types';
import { parseModel, versionChanges } from '../../design/model';

const ReadOnlyFlow = lazy(() => import('../../design/ReadOnlyFlow'));

export function FlowReview({ flow, active }: { flow: Flow; active: boolean }) {
  const { settings, disabled, change, flowStale } = useReviewEditor();
  const next = flow.model && parseModel(flow.model);
  const comparisons = flow.previous.map((item) => {
    const previous = parseModel(item.model);
    return {
      key: item.code + ':' + item.version,
      title: item.code + ' V' + item.version + ' · ' + item.bindings.join('、'),
      changes: previous && next ? versionChanges(previous, next) : null,
      model: item.model,
    };
  });
  function graph(model: string) {
    return (
      active && (
        <Suspense fallback={<Spin />}>
          <ReadOnlyFlow model={model} />
        </Suspense>
      )
    );
  }
  return (
    <Flex vertical gap="small">
      {flow.restricted && (
        <Alert
          type="warning"
          showIcon
          title="此流程包含受限能力，请核对参与人、业务服务和参数。"
          description={
            <Checkbox
              disabled={disabled || !next || flowStale}
              checked={settings.authorizations.includes(flow.code)}
              onChange={(event) => {
                const others = settings.authorizations.filter((code) => code !== flow.code);
                change({ authorizations: event.target.checked ? [...others, flow.code] : others });
              }}
            >
              同意在后续切换时授权此流程自动执行
            </Checkbox>
          }
        />
      )}
      {flowStale && (
        <Alert
          type="info"
          title="以下为上次核对的流程快照。映射或适用方案已修改，请先核对并试算，再确认差异和授权。"
          showIcon
        />
      )}
      {flow.details.map((item, index) => (
        <div key={index}>{item}</div>
      ))}
      {comparisons.map(({ key, title, changes }) => (
        <Alert
          key={key}
          type={changes ? 'info' : 'warning'}
          showIcon
          title={'与本地版本比较 · ' + title}
          description={
            changes
              ? changes.length
                ? changes.map((entry, index) => <div key={index}>{entry}</div>)
                : '节点、连线和变量配置相同'
              : '原流程或候选图无法读取'
          }
        />
      ))}
      {next && flow.model ? (
        <Collapse
          accordion
          destroyOnHidden
          items={[
            { key: 'candidate', label: '候选流程图', children: graph(flow.model) },
            ...comparisons.map(({ key, title, model }) => ({
              key,
              label: '原流程图 · ' + title,
              children: graph(model),
            })),
          ]}
        />
      ) : (
        <Alert type="warning" showIcon title="候选流程图暂不可用，请核对映射与流程依赖。" />
      )}
    </Flex>
  );
}
