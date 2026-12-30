import { Alert, Card, Empty, Flex, Table, Tabs, Typography } from 'antd';
import { DomainView } from '@/domain/common/registry/DomainView';
import type { DesignCatalog } from '../../billDesign/types';
import { PlanDetails } from '../PlanDetails';
import { ReferenceTable } from './ReferenceTable';
import { ReviewContext, reviewView } from './reviewContext';
import { trialValues } from './trialValues';
import type { Review, Settings } from './types';

export function ReviewTabs({
  value,
  onChange,
  onEdit,
  review,
  disabled,
  stale,
  tab,
  setTab,
  catalog,
  issues,
}: {
  value?: Settings;
  onChange?: (settings: Settings) => void;
  onEdit: (flowChanged: boolean) => void;
  review: Review;
  disabled: boolean;
  stale: 'flow' | 'result' | false;
  tab: string;
  setTab: (tab: string) => void;
  catalog: DesignCatalog;
  issues: string[];
}) {
  const settings = value ?? review.settings;
  function change(patch: Partial<Settings>) {
    if (disabled) return;
    // 参与人或适用范围变化后须先刷新快照再授权，试算样例和授权勾选本身不改变流程图。
    const flowChanged = !!(patch.routes || patch.mappings);
    onEdit(flowChanged);
    onChange?.({
      ...settings,
      ...patch,
      ...(flowChanged ? { authorizations: [] } : {}),
    });
  }
  return (
    <ReviewContext.Provider
      value={{ settings, change, disabled, flowStale: stale === 'flow', review }}
    >
      <Tabs
        activeKey={tab}
        onChange={setTab}
        items={[
          {
            key: 'references',
            label: '环境映射（' + review.references.length + '）',
            children: review.references.length ? (
              <ReferenceTable />
            ) : (
              <Empty description="流程未指定固定人员或角色" />
            ),
          },
          {
            key: 'routes',
            label: '适用方案（' + settings.routes.length + '）',
            children: (
              <DomainView viewKey={reviewView} resourceId="routes" active={tab === 'routes'} />
            ),
          },
          {
            key: 'samples',
            label: '匹配试算（' + settings.samples.length + '）',
            children: (
              <DomainView viewKey={reviewView} resourceId="samples" active={tab === 'samples'} />
            ),
          },
          {
            key: 'flows',
            label: '流程与授权',
            children: (
              <DomainView viewKey={reviewView} resourceId="flows" active={tab === 'flows'} />
            ),
          },
          {
            key: 'result',
            label: stale
              ? '影响与审核（待核对）'
              : issues.length
                ? '影响与审核（' + issues.length + ' 项待处理）'
                : '影响与审核',
            children: stale ? (
              <Alert
                type="info"
                showIcon
                title="核对后查看最新的组织范围、适用方案、匹配结果和阻断项。"
              />
            ) : (
              <Flex vertical gap="small">
                {issues.length > 0 ? (
                  <Alert
                    type="error"
                    title="以下问题会阻止核准或安装"
                    showIcon
                    description={issues.map((issue, index) => (
                      <div key={index}>{issue}</div>
                    ))}
                  />
                ) : (
                  <Alert
                    type="success"
                    title={
                      review.trials.length ? '未发现阻止核准的问题，路线推演仅供参考。' : '核对通过'
                    }
                    showIcon
                  />
                )}
                {review.candidate?.reviewTime && (
                  <Typography.Text type="secondary">
                    上次核准时间 {review.candidate.reviewTime} · 核准人 ID{' '}
                    {review.candidate.reviewerId}
                  </Typography.Text>
                )}
                {review.plan.impacts.map((item, index) => (
                  <Alert key={index} type="warning" showIcon title={item} />
                ))}
                {review.trials.length > 0 && (
                  <Table
                    size="small"
                    pagination={false}
                    tableLayout="fixed"
                    rowKey="index"
                    dataSource={review.trials}
                    columns={[
                      {
                        title: '试算输入',
                        width: 216,
                        render: (_value, trial) => trialValues(review, trial.index),
                      },
                      { title: '方案匹配', width: 350, dataIndex: 'match' },
                      {
                        title: '路线与风险',
                        render: (_value, trial) =>
                          trial.notes.map((note, index) => <div key={index}>{note}</div>),
                      },
                    ]}
                  />
                )}
                {review.details.length > 0 && (
                  <Card size="small" title="适用方案与组织范围">
                    <Flex vertical gap="small">
                      {review.details.map((item, index) => (
                        <div key={index}>{item}</div>
                      ))}
                    </Flex>
                  </Card>
                )}
                {review.seats.length > 0 && (
                  <Card size="small" title="参与人核对">
                    <Flex vertical gap="small">
                      {review.seats.map((item, index) => (
                        <div key={index}>{item}</div>
                      ))}
                    </Flex>
                  </Card>
                )}
              </Flex>
            ),
          },
          {
            key: 'resources',
            label: '方案内容',
            children: (
              <PlanDetails
                reviewMode="candidate"
                plan={review.plan}
                issues={issues}
                catalog={catalog}
              />
            ),
          },
        ]}
      />
    </ReviewContext.Provider>
  );
}
