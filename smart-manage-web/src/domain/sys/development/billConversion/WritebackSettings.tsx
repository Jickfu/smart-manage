import { Button, Flex, Select, Switch, Typography } from 'antd';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import type { BillObjectField } from '../billObject/types';
import { clearQuantity, controlsQuantity } from './mappingModel';
import type { SettingsProps, Writeback } from './types';

function option(field: BillObjectField) {
  const type = field.type === 'INTEGER' ? '整数' : '小数 ' + field.scale + ' 位';
  return { value: field.id, label: field.name + '（' + field.key + '） · ' + type };
}

/** 反写取已保存的值，允许选择目标合计，不能再从另一项累计反写取数。 */
function matches(receiver: BillObjectField, amount: BillObjectField) {
  return (
    !amount.accumulator &&
    receiver.type === amount.type &&
    (receiver.type === 'INTEGER' || (amount.scale ?? 0) <= (receiver.scale ?? 0))
  );
}

function FieldPicker({
  fields,
  label,
  value,
  disabled,
  onChange,
}: {
  fields: BillObjectField[];
  label: string;
  value?: string;
  disabled: boolean;
  onChange: (id: string) => void;
}) {
  const invalid = !!value && !fields.some((field) => field.id === value);
  return (
    <Select<string>
      className="sm-edit-control-full"
      aria-label={label}
      showSearch={{ optionFilterProp: 'label' }}
      value={value}
      options={fields.map(option)}
      disabled={disabled || !fields.length}
      status={invalid ? 'error' : undefined}
      labelRender={(item) => (invalid ? '字段失效或不匹配（' + value + '）' : item.label)}
      placeholder={fields.length ? '请选择字段' : '无匹配字段'}
      onChange={onChange}
    />
  );
}

export default function WritebackSettings({
  source,
  target,
  value,
  onChange,
  disabled,
  focus,
}: SettingsProps) {
  const { allowRepeat = false, writebacks = [] } = value;
  const confirm = useOperationConfirm();
  function changeRepeat(checked: boolean) {
    if (checked || value.grouping || !value.entries.some(controlsQuantity)) {
      onChange({ ...value, allowRepeat: checked });
      return;
    }
    void confirm({
      type: 'warning',
      title: '关闭重复下推',
      description:
        '关闭后将清除本规则所有分录的数量控制，保留字段映射。已生成的下游单据及明细关联不变。',
      confirmText: '确认关闭',
      onConfirm: () =>
        onChange({ ...value, allowRepeat: false, entries: value.entries.map(clearQuantity) }),
    });
  }
  const supported =
    source.definitionSource === 'METADATA' && target.definitionSource === 'METADATA';
  const receivers = supported
    ? source.fields.filter(
        (field) => field.accumulator && (field.type === 'INTEGER' || field.type === 'DECIMAL'),
      )
    : [];
  const available = receivers.filter((field) =>
    target.fields.some((amount) => matches(field, amount)),
  );
  const selected = new Set(writebacks.map((item) => item.sourceFieldId));
  const unused = available.filter((field) => !selected.has(field.id));
  function update(items: Writeback[]) {
    onChange({ ...value, writebacks: items });
  }
  function replace(index: number, next: Writeback) {
    update(writebacks.map((item, position) => (index === position ? next : item)));
  }
  const hint = !supported
    ? '累计反写仅适用于两端均由设计器发布的单据。'
    : !receivers.length
      ? '源单头没有可累计的字段。请在单据设计器中设置独立的只读整数或小数字段。'
      : !available.length
        ? '目标单头没有同类型、且小数位不超过源单的可用数值字段。'
        : '目标单据保存或提交时，按变动差额累计到源单。删除目标单据时冲回，试算不反写。';
  return (
    <Flex vertical gap="middle">
      <Flex align="center" gap="small" wrap>
        <span>允许重复下推</span>
        <Switch
          size="small"
          aria-label="允许重复下推"
          disabled={disabled}
          checked={allowRepeat}
          onChange={changeRepeat}
        />
        <Typography.Text type="secondary">
          {allowRepeat
            ? '同一源单可按本规则生成多张目标单据。可在实体关联设置分次下推数量，重复请求不会重复生成。'
            : '同一源单按本规则生成的目标单据删除后，才能再次下推。'}
        </Typography.Text>
      </Flex>
      {supported && source.operations.includes('WORKFLOW') && (
        <Typography.Text type="secondary">
          发布后可在{source.name}流程的自动节点选择本规则。每个审批轮次只生成一次{target.name}
          ，返回目标单据 ID。
        </Typography.Text>
      )}
      <Flex align="center" gap="small" wrap>
        <span>累计反写</span>
        {available.length > 0 && (
          <Select<string>
            aria-label="添加源单累计字段"
            className="sm-conversion-writeback-picker"
            value={null}
            showSearch={{ optionFilterProp: 'label' }}
            disabled={disabled || !unused.length || writebacks.length >= 100}
            options={unused.map(option)}
            placeholder={unused.length ? '添加源单累计字段' : '已添加全部可用字段'}
            onChange={(sourceFieldId) => update([...writebacks, { sourceFieldId }])}
          />
        )}
        <Typography.Text type="secondary">{hint}</Typography.Text>
      </Flex>
      {!!writebacks.length && (
        <EditableDetailTable
          editable={!disabled}
          scroll={{ x: 740 }}
          dataSource={writebacks.map((binding, key) => ({ ...binding, key }))}
          rowClassName={(binding) =>
            focus?.scope === 'writeback' &&
            (focus.fieldId ?? null) === (binding.sourceFieldId ?? null)
              ? 'sm-conversion-focused'
              : ''
          }
          columns={[
            {
              title: (
                <RequiredDetailColumnTitle>源单累计字段 · {source.name}</RequiredDetailColumnTitle>
              ),
              width: 300,
              render: (_, binding) => (
                <FieldPicker
                  fields={receivers.filter(
                    (field) => field.id === binding.sourceFieldId || unused.includes(field),
                  )}
                  label="源单累计字段"
                  value={binding.sourceFieldId}
                  disabled={disabled}
                  onChange={(sourceFieldId) =>
                    replace(binding.key, { sourceFieldId, targetFieldId: binding.targetFieldId })
                  }
                />
              ),
            },
            {
              title: (
                <RequiredDetailColumnTitle>
                  目标单取值字段 · {target.name}
                </RequiredDetailColumnTitle>
              ),
              width: 300,
              render: (_, binding) => {
                const receiver = receivers.find((field) => field.id === binding.sourceFieldId);
                return (
                  <FieldPicker
                    fields={
                      receiver ? target.fields.filter((amount) => matches(receiver, amount)) : []
                    }
                    label="目标单取值字段"
                    value={binding.targetFieldId}
                    disabled={disabled}
                    onChange={(targetFieldId) =>
                      replace(binding.key, { sourceFieldId: binding.sourceFieldId, targetFieldId })
                    }
                  />
                );
              },
            },
            {
              title: '操作',
              width: 84,
              render: (_, binding) => (
                <Button
                  type="link"
                  danger
                  disabled={disabled}
                  onClick={() => update(writebacks.filter((_, index) => index !== binding.key))}
                >
                  移除
                </Button>
              ),
            },
          ]}
        />
      )}
    </Flex>
  );
}
