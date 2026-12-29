import { Alert, Button, Flex } from 'antd';
import type { BillObjectDetail } from '../billObject/types';
import type { Issue } from './types';

interface PositionProps {
  source: BillObjectDetail;
  target: BillObjectDetail;
  item: Pick<Issue, 'scope' | 'fieldId' | 'row'>;
}

function positionText({ source, target, item }: PositionProps) {
  const { fieldId, scope, row } = item;
  if (scope === 'probe') return '临时试算项 · ' + (fieldId ?? '');
  if (scope === 'plugin') return '插件 · ' + (fieldId ?? '');
  if (scope === 'writeback') {
    const name = source.fields.find((field) => field.id === fieldId)?.name ?? fieldId;
    return name ? '累计反写 · ' + name : '累计反写';
  }
  const entry = target.entries.find((value) => value.id === scope);
  const field = (entry?.fields ?? target.fields).find((value) => value.id === fieldId);
  const name = scope === 'head' ? '单头' : (entry?.name ?? scope);
  return [
    name,
    typeof row === 'number' ? '第 ' + row + ' 行' : null,
    fieldId === 'bizDate' ? '业务日期' : (field?.name ?? fieldId),
  ]
    .filter(Boolean)
    .join(' · ');
}

export function IssuePosition(props: PositionProps) {
  const text = positionText(props);
  return <span title={text}>{text}</span>;
}

export function RuleIssues({
  issues,
  source,
  target,
  onFocus,
}: {
  issues: Issue[];
  source: BillObjectDetail;
  target: BillObjectDetail;
  onFocus: (issue: Issue) => void;
}) {
  if (!issues.length) return null;
  return (
    <Alert
      type="warning"
      showIcon
      title={'发现 ' + issues.length + ' 个问题'}
      description={
        <Flex vertical gap="small">
          {issues.map((issue, index) => (
            <Flex key={index} align="center" gap="small" wrap>
              <Button size="small" type="link" onClick={() => onFocus({ ...issue })}>
                <IssuePosition source={source} target={target} item={issue} />
              </Button>
              <span>{issue.message}</span>
            </Flex>
          ))}
        </Flex>
      }
    />
  );
}
