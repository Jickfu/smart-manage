import { useState } from 'react';
import { Button, Flex, Form, Select } from 'antd';
import AppModal from '@/domain/common/component/AppModal';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import {
  NumberFormatPreview,
  NumberSegmentEditor,
} from '../../base/numberRule/NumberSegmentEditor';
import { counterFields, formatError, normalizeSegments } from '../../base/numberRule/numberFormat';
import { numberScopeLabels, type NumberReference } from '../../base/numberRule/types';
import { numberingExample, type BillNumbering } from '../billRuntime/numbering';
import type { BillDefinition } from '../billRuntime/types';
import Property from './Property';

interface Props {
  definition: BillDefinition;
  onChange: (numbering: BillDefinition['numbering']) => void;
}

type Managed = Extract<BillNumbering, { source: 'MANAGED' }>;
type Reference = Pick<NumberReference, 'referenceKey' | 'variables'>;

function FormatExample({ reference }: { reference: Reference }) {
  const form = Form.useFormInstance<Managed>();
  const segments = Form.useWatch('segments', form);
  const resetPeriod = Form.useWatch('resetPeriod', form);
  const startValue = Form.useWatch('startValue', form);
  const scopeType = Form.useWatch('scopeType', form);
  const problem = formatError(segments ?? [], reference, resetPeriod, startValue);
  const sample =
    !problem && startValue && segments?.length
      ? numberingExample({ source: 'MANAGED', scopeType, startValue, resetPeriod, segments })
      : '';
  return <NumberFormatPreview preview={sample} problem={problem} />;
}

function RuleDialog({ definition, onChange, onClose }: Props & { onClose: () => void }) {
  const [form] = Form.useForm<Managed>();
  const [actionsHost, setActionsHost] = useState<HTMLDivElement | null>(null);
  const feedback = useOperationFeedback();
  const global = definition.masterData?.scope === 'GLOBAL';
  const reference: Reference = {
    referenceKey: definition.objectKey.replaceAll('.', '/') + '.number',
    variables: [
      { key: 'org.number', name: '组织编码', segmentType: 'VARIABLE' },
      { key: 'system.date', name: '系统日期', segmentType: 'DATE' },
    ],
  };
  if (!definition.masterData)
    reference.variables.unshift({ key: 'bill.bizDate', name: '业务日期', segmentType: 'DATE' });
  const existing = definition.numbering?.source === 'MANAGED' ? definition.numbering : undefined;
  const initial: Managed = existing ?? {
    source: 'MANAGED',
    scopeType: global ? 'GLOBAL' : 'ORG',
    resetPeriod: definition.masterData ? 'NEVER' : 'MONTH',
    startValue: 1,
    segments: definition.masterData
      ? [{ sort: 1, segmentType: 'SEQUENCE', length: 6, separator: '' }]
      : [
          { sort: 1, segmentType: 'DATE', value: 'bill.bizDate', format: 'yyyyMM', separator: '' },
          { sort: 2, segmentType: 'SEQUENCE', length: 6, separator: '' },
        ],
  };
  const scopes = global ? ['GLOBAL' as const] : ['ORG' as const, 'GLOBAL' as const];
  return (
    <AppModal
      open
      width={940}
      title="自动编号规则"
      onCancel={onClose}
      footer={
        <>
          <Button onClick={onClose}>取消</Button>
          <Button type="primary" onClick={() => form.submit()}>
            确定
          </Button>
        </>
      }
    >
      <Form
        form={form}
        layout="vertical"
        component="div"
        className="sm-edit-form sm-bd-dialog-content"
        variant="underlined"
        initialValues={{ ...initial, scopeType: global ? 'GLOBAL' : initial.scopeType, reference }}
        onFinish={({ scopeType, resetPeriod, startValue, segments }) => {
          // 仅传递规则声明。当前引用、示例值和计数器不进入设计包。
          onChange({
            source: 'MANAGED',
            scopeType,
            resetPeriod,
            startValue,
            segments: normalizeSegments(segments),
          });
          onClose();
        }}
        onFinishFailed={({ errorFields }) =>
          feedback.warning(errorFields[0]?.errors[0] ?? '请完善编号规则')
        }
      >
        <Flex vertical gap={10}>
          <EditFormFields
            fields={[
              {
                label: '流水作用域',
                dataIndex: 'scopeType',
                type: 'select',
                disabled: global,
                options: scopes.map((value) => ({ value, label: numberScopeLabels[value] })),
                rules: [{ required: true, message: '请选择流水作用域' }],
              },
              ...counterFields,
            ]}
          />
          <Flex justify="space-between" align="center">
            <span>编号格式</span>
            <div ref={setActionsHost} />
          </Flex>
          <NumberSegmentEditor
            editable
            actionsHost={actionsHost}
            preview={<FormatExample reference={reference} />}
          />
        </Flex>
      </Form>
    </AppModal>
  );
}

export default function NumberingSettings({ definition, onChange }: Props) {
  const [editing, setEditing] = useState(false);
  const value = definition.numbering;
  return (
    <>
      <Property title="编号方式">
        <Select
          aria-label="编号方式"
          value={value?.source ?? 'DEFAULT'}
          options={[
            { value: 'DEFAULT', label: definition.masterData ? '手工编码' : '系统 ID' },
            { value: 'MANAGED', label: '自动（随方案）' },
            { value: 'LOCAL', label: '自动（本地）' },
          ]}
          onChange={(source) => {
            if (source === 'MANAGED') setEditing(true);
            else onChange(source === 'LOCAL' ? { source } : undefined);
          }}
        />
      </Property>
      {value?.source === 'MANAGED' && (
        <Property title="编号规则">
          <Button type="link" onClick={() => setEditing(true)}>
            配置规则
          </Button>
        </Property>
      )}
      {value?.source === 'LOCAL' && (
        <div className="sm-bd-note">发布后，请在「编号规则」中为此对象设置默认规则。</div>
      )}
      {editing && (
        <RuleDialog definition={definition} onChange={onChange} onClose={() => setEditing(false)} />
      )}
    </>
  );
}
