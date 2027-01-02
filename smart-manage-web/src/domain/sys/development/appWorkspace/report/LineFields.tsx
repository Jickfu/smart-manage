import { Checkbox, Form, Select } from 'antd';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import type { LineReport, ReportDefinition, ReportSource } from '../../report/types';
import { bindValue, numericFields } from './designModel';

type Props = {
  source: ReportSource;
  model: ReportDefinition;
  onChange: (next: ReportDefinition) => void;
};
export default function LineFields({ source, model, onChange }: Props) {
  const lines = model.lines;
  const entries = source.entries?.filter((entry) => entry.id) ?? [];
  const main = entries.find((entry) => entry.id === lines?.entryId);
  const fields = [
    ...(source.entries?.find((entry) => !entry.id)?.fields ?? []),
    ...(entries.find((entry) => entry.id === main?.parentEntryId)?.fields ?? []).map((field) => ({
      ...field,
      name: '上级 · ' + field.name,
    })),
    ...(main?.fields ?? []),
  ];
  const options = fields.map((field) => ({ label: field.name, value: field.id }));
  const selected = options.filter((option) => lines?.columns.includes(option.value));
  const rules = source.rules?.filter(
    (rule) =>
      rule.entryId === lines?.entryId ||
      (lines?.mode === 'PROGRESS' &&
        entries.some(
          (entry) =>
            entry.id === rule.entryId &&
            entry.parentEntryId === lines.entryId &&
            entry.parentQuantityFieldId &&
            entry.quantityFieldId === rule.fieldId,
        )),
  );
  function switchMode(mode: LineReport['mode'] | 'HEAD', entryId?: string) {
    const next = entries.find((entry) => entry.id === entryId) ?? entries[0];
    onChange(
      bindValue({
        ...model,
        lines:
          mode === 'HEAD' || !next?.id
            ? undefined
            : {
                mode,
                entryId: next.id,
                columns: next.fields.slice(0, 8).map((field) => field.id),
                drill: true,
                descending: false,
              },
      }),
    );
  }
  function update(values: Partial<LineReport>) {
    if (lines) onChange({ ...model, lines: { ...lines, ...values } });
  }
  if (!entries.length) return null;
  return (
    <>
      <FormFieldCell>
        <Form.Item label="一行代表" className="sm-edit-field-content">
          <Select<LineReport['mode'] | 'HEAD'>
            aria-label="一行代表"
            value={lines?.mode ?? 'HEAD'}
            options={[
              { value: 'HEAD', label: '单头统计', disabled: source.code },
              { value: 'DETAIL', label: '一条明细或计划' },
              { value: 'PROGRESS', label: '一条明细的执行进度', disabled: !source.rules?.length },
              { value: 'ALLOCATION', label: '一笔来源分配', disabled: !source.rules?.length },
            ]}
            onChange={(value) => switchMode(value, lines?.entryId)}
          />
        </Form.Item>
      </FormFieldCell>
      {lines && (
        <>
          <FormFieldCell>
            <Form.Item label="主分录" className="sm-edit-field-content">
              <Select
                aria-label="主分录"
                value={lines.entryId}
                options={entries.map((entry) => ({ value: entry.id!, label: entry.name }))}
                onChange={(id) => switchMode(lines.mode, id)}
              />
            </Form.Item>
          </FormFieldCell>
          {lines.mode !== 'DETAIL' && (
            <FormFieldCell>
              <Form.Item label="计量规则" className="sm-edit-field-content">
                <Select
                  aria-label="计量规则"
                  value={lines.ruleNumber && lines.ruleNumber + '/' + lines.measuredEntryId}
                  options={rules?.map((rule) => ({
                    value: rule.number + '/' + rule.entryId,
                    label:
                      rule.number +
                      ' · ' +
                      entries.find((entry) => entry.id === rule.entryId)?.name,
                  }))}
                  onChange={(key) => {
                    const rule = rules?.find((item) => item.number + '/' + item.entryId === key);
                    if (!rule) return;
                    const metricId =
                      rule.entryId === lines.entryId
                        ? rule.fieldId
                        : entries.find((entry) => entry.id === rule.entryId)?.parentQuantityFieldId;
                    const metric =
                      lines.mode === 'PROGRESS'
                        ? numericFields(main?.fields ?? []).find((field) => field.id === metricId)
                        : undefined;
                    onChange(
                      bindValue(
                        {
                          ...model,
                          lines: {
                            ...lines,
                            ruleNumber: rule.number,
                            measuredEntryId: rule.entryId,
                            measureFieldId: rule.fieldId,
                            columns: metric
                              ? [...new Set([...lines.columns, metric.id])]
                              : lines.columns,
                          },
                        },
                        metric,
                      ),
                    );
                  }}
                />
              </Form.Item>
            </FormFieldCell>
          )}
          <FormFieldCell>
            <Form.Item label="输出列" className="sm-edit-field-content">
              <Select
                mode="multiple"
                maxTagCount="responsive"
                aria-label="输出列"
                value={lines.columns}
                options={options.map((option) => ({
                  ...option,
                  disabled: lines.mode === 'PROGRESS' && option.value === model.fieldId,
                }))}
                onChange={(columns) =>
                  update({
                    columns,
                    unitFieldId: columns.includes(lines.unitFieldId ?? '')
                      ? lines.unitFieldId
                      : undefined,
                    sortFieldId: columns.includes(lines.sortFieldId ?? '')
                      ? lines.sortFieldId
                      : undefined,
                  })
                }
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell>
            <Form.Item label="单位或币种列" className="sm-edit-field-content">
              <Select
                aria-label="单位或币种列"
                allowClear
                placeholder="按所选列分别汇总"
                value={lines.unitFieldId}
                options={selected.filter((item) =>
                  fields.some(
                    (field) =>
                      field.id === item.value && ['TEXT', 'ENUM', 'REFERENCE'].includes(field.type),
                  ),
                )}
                onChange={(value) => update({ unitFieldId: value })}
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell>
            <Form.Item label="排序列" className="sm-edit-field-content">
              <Select
                aria-label="排序列"
                allowClear
                value={lines.sortFieldId}
                options={selected}
                onChange={(value) => update({ sortFieldId: value })}
              />
            </Form.Item>
          </FormFieldCell>
          <FormFieldCell>
            <Form.Item label="显示设置" className="sm-edit-field-content">
              <Checkbox
                checked={lines.descending}
                disabled={!lines.sortFieldId}
                onChange={(event) => update({ descending: event.target.checked })}
              >
                倒序
              </Checkbox>
              <Checkbox
                checked={lines.drill}
                onChange={(event) => update({ drill: event.target.checked })}
              >
                可打开单据
              </Checkbox>
            </Form.Item>
          </FormFieldCell>
        </>
      )}
    </>
  );
}
