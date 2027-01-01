import { Alert, Flex, Tag, Typography } from 'antd';
import { ResourceChanges } from '../../delivery/ResourceChanges';
import { identity, statusNames, type ResourceOption } from './planning';
import type { PlanDetail, PlanStatus } from './types';

const tagColor = { DRAFT: 'default', CHECKED: 'processing', SUCCESS: 'success', FAILED: 'error' };
const resultType = { DRAFT: 'info', CHECKED: 'info', SUCCESS: 'success', FAILED: 'error' } as const;
export function PlanStatusTag({ status }: { status: PlanStatus }) {
  return <Tag color={tagColor[status]}>{statusNames[status]}</Tag>;
}

export function ReleaseResult({
  plan,
  options,
  requestId,
}: {
  plan?: PlanDetail;
  options: ResourceOption[];
  requestId?: string;
}) {
  if (!plan)
    return (
      <Typography.Text type="secondary">
        请保存当前计划后进行预检，核对变更以及依赖影响。
      </Typography.Text>
    );
  const completed = plan.status === 'SUCCESS';
  const failed = plan.status === 'FAILED';
  // 预检步骤按目标编码返回，复制或替换的资料不能按来源编码查找。
  const masterSources = new Set(options.filter((item) => item.master).map(identity));
  const masters = new Set(
    plan.items.filter((item) => masterSources.has(identity(item))).map((item) => item.targetKey),
  );
  // 不同来源可替换为同一份资料，按本版回执的步骤序号区分各自的映射。
  const items = plan.steps.map((step, index) => ({
    ...step,
    stepKey: [plan.id, plan.version, index].join(':'),
    changes: step.details,
    objectKind:
      step.kind === 'BILL' && masters.has(step.key) ? ('MASTER_DATA' as const) : undefined,
  }));
  return (
    <Flex vertical gap="small">
      {requestId && (
        <Alert
          showIcon
          type="warning"
          title="未取得执行结果，请刷新计划核对，或按原请求重试。"
          description={<Typography.Text copyable>{requestId}</Typography.Text>}
        />
      )}
      {plan.issues.length > 0 && (
        <Alert
          showIcon
          type="error"
          title="请先处理以下问题"
          description={
            <ul>
              {plan.issues.map((issue, index) => (
                <li key={index}>{issue}</li>
              ))}
            </ul>
          }
        />
      )}
      {(plan.message || completed || failed) && (
        <Alert
          showIcon
          type={resultType[plan.status]}
          title={plan.message || (completed ? '计划已执行' : '执行失败')}
        />
      )}
      {!items.length && !plan.issues.length && !plan.message && !completed && !failed && (
        <Typography.Text type="secondary">请进行预检，核对变更以及依赖影响。</Typography.Text>
      )}
      {!!items.length && (
        <ResourceChanges
          rowKey={(item) => item.stepKey}
          items={items}
          executed={completed}
          columns={[
            {
              title: '原发布版本',
              dataIndex: 'previousVersion',
              width: 118,
              render: (value: number) => (value ? 'V' + value : '—'),
            },
            {
              title: completed ? '发布版本' : '计划版本',
              dataIndex: 'version',
              width: 118,
              render: (value: number) => (value ? 'V' + value : '—'),
            },
          ]}
        />
      )}
    </Flex>
  );
}
