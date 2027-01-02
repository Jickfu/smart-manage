import { useState } from 'react';
import { Alert, Flex, Select, Typography } from 'antd';
import type { DomainViewProps } from '@/domain/common/registry/domainExtensions';
import { useReviewEditor } from '@/domain/sys/development/appSolution/review/reviewContext';
import type { BusinessFields } from '../../design/types';
import { Routes } from './Routes';
import { Samples } from './Samples';
import { FlowReview } from './FlowReview';
import '../../design/flow.css';

export default function SolutionReview({ resourceId, active }: DomainViewProps) {
  const { review } = useReviewEditor();
  const [selection, setSelection] = useState<string>();
  const trial = resourceId === 'samples';
  const sources = trial
    ? [...new Map(review.flows.map((flow) => [flow.business, flow])).values()]
    : review.flows;
  const selected = sources.find((item) => item.code === selection) ?? sources[0];
  if (!selected)
    return <Alert type="warning" title="没有可用的候选流程，请先核对方案依赖。" showIcon />;
  const fields: BusinessFields = {
    key: selected.business,
    conditionFields: selected.fields,
    conditionLabels: selected.conditionLabels,
    detailFields: selected.collections,
    detailLabels: selected.detailLabels,
    fieldHints: selected.fieldHints,
  };
  function caption(code: string, business: string) {
    const item = review.plan.items.find((entry) =>
      trial
        ? entry.kind === 'BILL' && entry.key === business
        : entry.kind === 'FLOW' && entry.key === code,
    );
    return item
      ? item.name + ' · ' + item.key + ' V' + item.sourceVersion
      : trial
        ? business
        : code;
  }
  return (
    <Flex vertical gap="small">
      <div className="sm-wf-section">
        {sources.length === 1 ? (
          <Typography.Text>{caption(selected.code, selected.business)}</Typography.Text>
        ) : (
          <Select
            aria-label={trial ? '选择试算单据' : '选择审批流程'}
            variant="underlined"
            value={selected.code}
            onChange={setSelection}
            options={sources.map(({ code, business }) => ({
              value: code,
              label: caption(code, business),
            }))}
          />
        )}
        <Typography.Text type="secondary">
          {trial ? '样例仅用于匹配试算，不会提交单据。' : selected.business}
        </Typography.Text>
      </div>
      {trial ? (
        <Samples fields={fields} />
      ) : resourceId === 'routes' ? (
        <Routes fields={fields} flow={selected.code} />
      ) : (
        <FlowReview flow={selected} active={active} />
      )}
    </Flex>
  );
}
