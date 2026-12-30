import { useState, type Key, type ReactNode } from 'react';
import { Form, Input } from 'antd';
import { EditableDetailTable } from '@/domain/common/component/EditableDetailTable';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { availableDetails, availableFields, type DetailChoice } from './model';
import type { BusinessFields, FlowModel } from './types';

interface Props {
  business?: BusinessFields;
  maxColumns?: 2 | 4;
  model?: FlowModel;
  samples: Record<string, string>;
  disabled?: boolean;
  onChange: (next: Record<string, string>) => void;
  children?: ReactNode;
}

/** 明细每行独立序列化，保留数值原文。选中状态和行号仅供编辑，不能混入提交的业务字段。 */
function SampleTable({
  detail,
  samples,
  onChange,
  disabled,
}: Pick<Props, 'samples' | 'onChange' | 'disabled'> & { detail: DetailChoice }) {
  const [selected, setSelected] = useState<Key[]>([]);
  const rows = JSON.parse(samples[detail.value] ?? '[]') as Record<string, string>[];
  const update = (next: Record<string, string>[]) =>
    onChange({ ...samples, [detail.value]: JSON.stringify(next) });
  return (
    <section>
      <div className="sm-wf-section">
        <strong>
          {detail.label}（{rows.length} 行）
        </strong>
        <EditSectionActionButton
          disabled={disabled || rows.length >= 1000}
          onClick={() => update([...rows, {}])}
        >
          新增明细行
        </EditSectionActionButton>
        <EditSectionActionButton
          danger
          disabled={disabled || !selected.length}
          onClick={() => {
            update(rows.filter((_, index) => !selected.includes(index)));
            setSelected([]);
          }}
        >
          删除选中行
        </EditSectionActionButton>
      </div>
      <EditableDetailTable<{ key: number; row: Record<string, string> }>
        editable={!disabled}
        dataSource={rows.map((row, index) => ({ key: index, row }))}
        selectedRowKeys={selected}
        onSelectedRowKeysChange={setSelected}
        columns={detail.fields.map((field) => ({
          title: field.label,
          key: field.value,
          width: 160,
          render: (_value, { row, key }) => (
            <Input
              variant="borderless"
              aria-label={detail.label + '第' + (key + 1) + '行' + field.label}
              value={row[field.value] ?? ''}
              placeholder={field.type === 'NUMBER' ? '输入数值' : '输入文本'}
              disabled={disabled}
              onChange={(event) => {
                const next = { ...row, [field.value]: event.target.value };
                if (!event.target.value) delete next[field.value];
                update(rows.map((current, index) => (index === key ? next : current)));
              }}
            />
          ),
        }))}
      />
    </section>
  );
}

/** 模拟与试算只提交用户填写的样例。清空输入后应重新使用来源字段或默认值。 */
export function TrialInputs({
  business,
  model,
  samples,
  disabled,
  onChange,
  children,
  maxColumns = 2,
}: Props) {
  const details = availableDetails(business);
  return (
    <Form layout="vertical" className="sm-edit-form">
      <FormFieldGrid maxColumns={maxColumns}>
        {children}
        {availableFields(business, model)
          .filter((field) => !details.some((detail) => detail.value === field.value))
          .map((field, index) => (
            <FormFieldCell key={field.value + ':' + index}>
              <Form.Item className="sm-edit-field-content" label={field.label}>
                <Input
                  variant="underlined"
                  aria-label={field.label}
                  disabled={disabled}
                  value={samples[field.value] ?? ''}
                  placeholder={field.type === 'NUMBER' ? '输入数值' : '输入文本'}
                  onChange={(event) => {
                    const sample = event.target.value;
                    const next = { ...samples, [field.value]: sample };
                    if (!sample) delete next[field.value];
                    onChange(next);
                  }}
                />
              </Form.Item>
            </FormFieldCell>
          ))}
      </FormFieldGrid>
      {details.map((detail) => (
        <SampleTable
          key={business?.key + ':' + detail.value}
          detail={detail}
          samples={samples}
          onChange={onChange}
          disabled={disabled}
        />
      ))}
    </Form>
  );
}
