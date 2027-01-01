import { Form, Input, Select, Typography } from 'antd';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import type { BillField } from '../../billRuntime/types';
import { isReference } from '../../billRuntime/billValues';
import { useFunctions } from '../../formula/useFunctions';
import type { Fill } from '../../delivery/evolution';
import { RuleValue } from '../RuleValue';
import { fieldOptions, sameKind } from '../designOptions';

interface Props {
  field: BillField;
  sources: BillField[];
  value?: Fill;
  change: (next?: Fill) => void;
}

export function FillSettings({ field, sources, value, change }: Props) {
  const reference = isReference(field);
  const formula = useFunctions(value?.mode === 'FORMULA');
  const functions = (formula.isEnabled && !formula.error ? (formula.data ?? []) : []).filter(
    (item) =>
      (item.kind === 'FORMULA' || item.kind === 'BUILTIN') &&
      item.returnType === field.type &&
      item.parameters.every((parameter) =>
        sources.some((source) => source.type === parameter.type),
      ),
  );
  const selected = functions.find((item) => item.key === value?.value);
  const options = fieldOptions(sources.filter((source) => sameKind(source, field)));
  const mode = value?.mode;
  return (
    <>
      <FormFieldCell fullWidth>
        <Form.Item className="sm-edit-field-content" label="存量空值处理">
          <Select
            aria-label="存量空值处理"
            value={mode ?? 'NONE'}
            options={[
              { value: 'NONE', label: '不回填，预检时核对空值' },
              reference
                ? { value: 'CODE', label: '按资料编码补齐' }
                : { value: 'FIXED', label: '固定值' },
              { value: 'FIELD', label: '同一行字段', disabled: !options.length },
              ...(!reference && field.type !== 'ENUM'
                ? [{ value: 'FORMULA', label: '纯计算公式' }]
                : []),
            ]}
            onChange={(next) =>
              change(
                next === 'NONE' ? undefined : { fieldId: field.id, mode: next as Fill['mode'] },
              )
            }
          />
        </Form.Item>
      </FormFieldCell>
      {value && mode === 'FIXED' && (
        <FormFieldCell fullWidth>
          <Form.Item className="sm-edit-field-content" label="固定值" required>
            <RuleValue
              field={field}
              value={value.value}
              single
              onChange={(next) =>
                change({ ...value, value: next == null ? undefined : String(next) })
              }
            />
          </Form.Item>
        </FormFieldCell>
      )}
      {value && mode === 'CODE' && (
        <FormFieldCell fullWidth>
          <Form.Item
            className="sm-edit-field-content"
            label="资料编码"
            required
            extra={
              '按目标环境的 ' +
              (field.category ?? field.objectRef?.objectKey ?? '基础资料') +
              ' 解析，不填写内部 ID。'
            }
          >
            <Input
              aria-label="资料编码"
              value={value.value ?? ''}
              placeholder="填写已启用资料的业务编码"
              onChange={(event) => change({ ...value, value: event.target.value })}
            />
          </Form.Item>
        </FormFieldCell>
      )}
      {value && mode === 'FIELD' && (
        <FormFieldCell fullWidth>
          <Form.Item className="sm-edit-field-content" label="来源字段" required>
            <Select
              aria-label="来源字段"
              showSearch={{ optionFilterProp: 'label' }}
              options={options}
              value={value.sources?.[0]}
              onChange={(id) => change({ ...value, sources: [id] })}
            />
          </Form.Item>
        </FormFieldCell>
      )}
      {value && mode === 'FORMULA' && (
        <>
          <FormFieldCell fullWidth>
            <Form.Item
              className="sm-edit-field-content"
              label="计算公式"
              required
              extra={
                value.digest &&
                value.digest !== selected?.formula?.digest &&
                !formula.isFetching ? (
                  <Typography.Text type="warning">
                    所选版本不可用或已更新，请重新选取公式并核对参数。
                  </Typography.Text>
                ) : (
                  '仅允许已发布的纯计算公式和内置函数，参数取自同行的已发布字段。'
                )
              }
            >
              <Select
                aria-label="计算公式"
                showSearch={{ optionFilterProp: 'label' }}
                loading={formula.isFetching}
                value={value.value ?? undefined}
                placeholder="选择公式"
                notFoundContent="没有可用的匹配公式"
                options={functions.map((item) => ({
                  value: item.key,
                  label: item.name + ' · ' + item.key,
                }))}
                onSelect={(key) => {
                  const chosen = functions.find((item) => item.key === key);
                  if (!chosen) return;
                  change({
                    fieldId: field.id,
                    mode: 'FORMULA',
                    value: key,
                    digest: chosen.formula?.digest,
                    sources: chosen.parameters.map(() => ''),
                  });
                }}
              />
            </Form.Item>
          </FormFieldCell>
          {selected?.parameters.map((parameter, index) => (
            <FormFieldCell key={parameter.key}>
              <Form.Item className="sm-edit-field-content" label={parameter.name} required>
                <Select
                  aria-label={'公式参数 ' + parameter.name}
                  options={fieldOptions(sources.filter((item) => item.type === parameter.type))}
                  value={value.sources?.[index] || undefined}
                  onChange={(id) => {
                    const args = selected.parameters.map((_item, position) =>
                      position === index ? id : (value.sources?.[position] ?? ''),
                    );
                    change({ ...value, sources: args });
                  }}
                />
              </Form.Item>
            </FormFieldCell>
          ))}
        </>
      )}
    </>
  );
}
