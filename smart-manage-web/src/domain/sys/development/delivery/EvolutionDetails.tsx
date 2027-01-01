import { Alert, Flex, Table, Tag, Typography } from 'antd';
import { stepNames, type BillEvolution } from './evolution';

const sourceNames = { FIXED: '固定值', CODE: '资料编码', FIELD: '同行字段', FORMULA: '纯计算公式' };

export function EvolutionDetails({
  evolution,
  executed = false,
  showSamples = false,
  notes = evolution.changes,
}: {
  evolution: BillEvolution;
  executed?: boolean;
  showSamples?: boolean;
  notes?: string[];
}) {
  const { steps, issues } = evolution;
  // 后端摘要包括结构步骤和其他业务影响，已列入表格的步骤不再重复堆到表格上方。
  const descriptions = new Set(steps.map((step) => step.description));
  const extra = notes.filter((note) => !descriptions.has(note));
  const methods = new Map(evolution.fills.map((item) => [item.fieldId, sourceNames[item.mode]]));
  const rows = steps.map((step, index) => ({
    ...step,
    order: index + 1,
    affected: step.kind === 'BACKFILL' ? step.affected : '—',
    passed: step.kind === 'BACKFILL' ? step.passed : '—',
    method: step.kind === 'BACKFILL' && step.fieldId ? methods.get(step.fieldId) : undefined,
  }));
  const data = steps.some((step) => step.kind === 'BACKFILL');
  const samples = showSamples && steps.some((step) => !!step.samples?.length);
  return (
    <Flex vertical gap="small">
      {extra.map((note, index) => (
        <div key={index}>{note}</div>
      ))}
      {!!issues.length && (
        <Alert
          showIcon
          type="error"
          title="以下问题需要处理"
          description={
            <ul>
              {issues.map((issue, index) => (
                <li key={index}>{issue}</li>
              ))}
            </ul>
          }
        />
      )}
      {data && (
        <Typography.Text type="secondary">
          {executed ? '受影响数按各步骤分别记录。' : '以下为预检结果，检查时不会写入业务数据。'}
          同一记录可涉及多个步骤，已有非空值保持不变。
          {samples && '展开步骤可查看样例。'}
        </Typography.Text>
      )}
      {!!rows.length && (
        <Table
          size="small"
          rowKey="order"
          dataSource={rows}
          pagination={false}
          tableLayout="fixed"
          scroll={{ x: data ? 1120 : 974 }}
          expandable={
            samples
              ? {
                  rowExpandable: (step) => !!step.samples?.length,
                  expandedRowRender: (step) => (
                    <ul>
                      {step.samples.map((line, index) => (
                        <li key={index}>{line}</li>
                      ))}
                    </ul>
                  ),
                }
              : undefined
          }
          columns={[
            { title: '顺序', dataIndex: 'order', width: 50 },
            {
              title: '操作',
              width: 90,
              render: (_value, step) => <Tag>{stepNames[step.kind] ?? step.kind}</Tag>,
            },
            { title: '名称', dataIndex: 'name', width: 96 },
            { title: '业务编码', dataIndex: 'key', width: 100 },
            { title: '物理表', dataIndex: 'tableName', width: 136 },
            { title: '物理列', dataIndex: 'column', width: 120 },
            { title: '变更前', dataIndex: 'before', width: 104 },
            { title: '变更后', dataIndex: 'after', width: 104 },
            ...(data
              ? [
                  { title: '影响行数', dataIndex: 'affected', width: 73, align: 'right' as const },
                  { title: '通过行数', dataIndex: 'passed', width: 73, align: 'right' as const },
                ]
              : []),
            {
              title: '说明',
              render: (_value, step) => (
                <>
                  {step.method && <div>取值方式　{step.method}</div>}
                  {step.description}
                </>
              ),
            },
          ]}
        />
      )}
    </Flex>
  );
}
