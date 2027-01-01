import { useLayoutEffect, useRef, useState } from 'react';
import { Alert, Button, Flex, Form, Table, Tabs, Typography } from 'antd';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import AppModal from '@/domain/common/component/AppModal';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import RefSelector from '@/domain/common/component/RefSelector';
import { RequestErrorDescription } from '@/domain/common/component/RequestErrorState';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useUserStore } from '@/stores/user';
import { billConversionApi } from './api';
import CandidateBill from './CandidateBill';
import { controlsQuantity } from './mappingModel';
import { billConversionKeys } from './queryKeys';
import { IssuePosition, RuleIssues } from './RuleIssues';
import type { Design } from './ruleVersion';
import type { Issue, Probe, Simulation, SourceItem, Trace } from './types';

interface Props {
  open: boolean;
  design: Design;
  probes: Probe[];
  orgId: string;
  onClose: () => void;
  onFocus: (issue: Issue) => void;
}

const status = {
  PASSED: { type: 'success', title: '试算通过' },
  PARTIAL: { type: 'warning', title: '部分校验' },
  NOT_APPLICABLE: { type: 'info', title: '规则不适用' },
  FAILED: { type: 'error', title: '试算失败' },
} as const;

function traceValue(value: Trace['value']) {
  if (typeof value === 'boolean') return value ? '是' : '否';
  return Array.isArray(value) ? value.join('、') : (value ?? '—');
}

function SimulationResult({
  result,
  design,
  onFocus,
}: Pick<Props, 'design' | 'onFocus'> & { result: Simulation }) {
  const { target } = design;
  const tabs = [
    ...(result.head
      ? [
          {
            key: 'bill',
            label: '候选单据',
            children: <CandidateBill target={target} result={result} />,
          },
        ]
      : []),
    {
      key: 'trace',
      label: '取值依据（' + result.traces.length + '）',
      children: (
        <Table
          size="small"
          rowKey="index"
          pagination={{ pageSize: 20, showSizeChanger: false }}
          scroll={{ x: 932 }}
          dataSource={result.traces.map((trace, index) => ({ ...trace, index }))}
          columns={[
            {
              title: '目标位置',
              key: 'target',
              width: 220,
              ellipsis: true,
              render: (_value, item) => (
                <IssuePosition source={design.source} target={target} item={item} />
              ),
            },
            { title: '取值', dataIndex: 'value', width: 180, ellipsis: true, render: traceValue },
            {
              title: '来源行标识',
              dataIndex: 'sourceRowIds',
              width: 160,
              ellipsis: true,
              render: (ids: string[]) => ids.join('、') || '—',
            },
            { title: '转换过程', dataIndex: 'description', ellipsis: true },
          ]}
        />
      ),
    },
    ...(result.skipped.length
      ? [
          {
            key: 'skipped',
            label: '未执行（' + result.skipped.length + '）',
            children: (
              <ul>
                {result.skipped.map((text, index) => (
                  <li key={index}>{text}</li>
                ))}
              </ul>
            ),
          },
        ]
      : []),
  ];
  return (
    <>
      <Alert
        {...status[result.status]}
        showIcon
        description={
          result.skipped.length
            ? '有 ' + result.skipped.length + ' 项未执行，详见未执行清单。'
            : undefined
        }
      />
      <RuleIssues issues={result.issues} source={design.source} target={target} onFocus={onFocus} />
      <Tabs items={tabs} />
    </>
  );
}

type SourceRow = Pick<SourceItem, keyof SourceItem>;
interface Trial {
  request: AbortController;
  rule: Design['rule'];
  probes: Probe[];
  item: SourceRow;
  date: ReturnType<typeof beijingNow>;
  orgId: string;
  result?: Simulation;
  error?: unknown;
}

export default function SimulationDialog({ open, design, probes, orgId, onClose, onFocus }: Props) {
  const { rule, source, target } = design;
  const orgName = useUserStore((state) => state.userInfo?.currentOrgName);
  const [item, setItem] = useState<SourceRow | null>(null);
  const [date, setDate] = useState<ReturnType<typeof beijingNow> | null>(() => beijingNow());
  const [trial, setTrial] = useState<Trial>();
  const jump = useRef<Issue | undefined>(undefined);
  // 只有选单与日期跨弹框保留。规则、参数或授权上下文变化时丢弃在途响应和旧候选。
  if (
    trial &&
    (!open ||
      trial.rule !== rule ||
      trial.probes !== probes ||
      trial.orgId !== orgId ||
      trial.date !== date ||
      trial.item !== item)
  )
    setTrial(undefined);
  const pending = trial?.request;
  const result = trial?.result;
  const error = trial?.error;
  const running = !!trial && !result && !error;
  useLayoutEffect(() => () => pending?.abort(), [pending]);
  async function run() {
    if (!item || !date || running) return;
    const request = new AbortController();
    const started = { request, rule, probes, orgId, date, item };
    setTrial(started);
    try {
      const next = await billConversionApi.simulate(
        {
          rule,
          probes,
          sourceId: item.id,
          sourceVersion: item.version,
          expectedOrgId: orgId,
          businessDate: date.format(DATE_FORMAT),
        },
        request.signal,
      );
      if (!request.signal.aborted)
        setTrial((current) => (current === started ? { ...started, result: next } : current));
    } catch (reason) {
      if (!request.signal.aborted)
        setTrial((current) => (current === started ? { ...started, error: reason } : current));
    }
  }
  return (
    <AppModal
      open={open}
      title="转换试算"
      width={1152}
      bodyMode="fixed"
      className="sm-conversion-trial"
      classNames={{ container: 'sm-conversion-trial-layout' }}
      onCancel={onClose}
      footer={null}
      resizable
      afterClose={() => {
        // 等待弹框解除焦点限制后再定位，避免关闭动画结束时焦点回到“试算”按钮。
        if (jump.current) onFocus(jump.current);
        jump.current = undefined;
      }}
    >
      <div className="sm-conversion-trial-scroll">
        <Flex vertical gap="middle" className="sm-conversion-dialog-content">
          <Flex align="center" wrap gap="middle">
            <span>
              {source.name} V{source.version} → {target.name} V{target.version}
            </span>
            <span>当前组织　{orgName || orgId}</span>
            <Typography.Text type="secondary">
              使用当前配置试算，不保存单据或分配编号。
              {rule.entries.some(controlsQuantity) &&
                '分次下推按符合条件的源行原量试算，不扣除已推量。'}
            </Typography.Text>
          </Flex>
          <Flex align="center" wrap gap="middle">
            <Form layout="vertical" variant="underlined" className="sm-edit-form">
              <FormFieldGrid maxColumns={2}>
                <FormFieldCell>
                  <Form.Item label="源单据" className="sm-edit-field-content" required>
                    <RefSelector<SourceRow>
                      selectorKey={[...billConversionKeys.all, 'source', rule.source, orgId]}
                      modalTitle={'选择' + source.name + '（按完整单号查询）'}
                      placeholder="选择源单据"
                      value={item}
                      onChange={(record) => setItem(Array.isArray(record) ? null : record)}
                      fieldNames={{ key: 'id', label: 'number' }}
                      displayRender={(row) => row.number}
                      fetchFn={({ pageNum, pageSize, keyword }) =>
                        billConversionApi.sourcePage({
                          ...rule.source,
                          expectedOrgId: orgId,
                          pageNum,
                          pageSize,
                          number: keyword?.trim() || undefined,
                        })
                      }
                      columns={[
                        { title: '单据编号', dataIndex: 'number' },
                        { title: '业务日期', dataIndex: 'bizDate', width: 140 },
                        {
                          title: '单据状态',
                          dataIndex: 'billStatus',
                          width: 118,
                          render: (value) =>
                            standardBillStatusCatalog.get(String(value))?.label ?? String(value),
                        },
                        { title: '数据版本', dataIndex: 'version', width: 88 },
                      ]}
                    />
                  </Form.Item>
                </FormFieldCell>
                <FormFieldCell>
                  <Form.Item label="业务日期" className="sm-edit-field-content" required>
                    <BeijingDatePicker
                      aria-label="业务日期"
                      className="sm-edit-control-full"
                      value={date}
                      onChange={setDate}
                      format={DATE_FORMAT}
                    />
                  </Form.Item>
                </FormFieldCell>
              </FormFieldGrid>
            </Form>
            <Button
              type="primary"
              loading={running}
              disabled={!item || !date}
              onClick={() => void run()}
            >
              开始试算
            </Button>
            {item && (
              <Typography.Text type="secondary">
                源单版本 V{item.version}　标识 {item.id}
              </Typography.Text>
            )}
          </Flex>
          {!!error && (
            <Alert
              type="error"
              showIcon
              title={<RequestErrorDescription error={error} fallbackMessage="试算失败，请重试" />}
            />
          )}
          {result && (
            <SimulationResult
              design={design}
              result={result}
              onFocus={(issue) => {
                jump.current = issue;
                onClose();
              }}
            />
          )}
        </Flex>
      </div>
    </AppModal>
  );
}
