import { OperationConfirmContext } from '@/domain/common/component/OperationConfirmProvider';
import { confirmEntryCarry } from './referenceCarry';
import { selectionContext, selectionIds } from './referenceSelection';
import { useContext, useMemo, type HTMLAttributes } from 'react';
import { Form, Input, InputNumber, Select } from 'antd';
import type { Rule } from 'antd/es/form';
import { FormFieldCell } from '@/domain/common/page/edit/FormFieldLayout';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { normalizeDateTimeText } from '@/domain/common/component/beijingTime';
import { datePickerBinding } from '@/domain/common/page/edit/dateFormValue';
import BillChoiceInput from './BillChoiceInput';
import BillReferenceInput from './BillReferenceInput';
import { ReferenceResolutionContext } from './referenceResolution';
import { isReference, isEnum, isMultiple, isEmpty } from './billValues';
import { controlTitle, valueAppearance } from './controlAppearance';
import { compareField, fieldState, fieldKey } from './fieldRules';
import { fieldRuleState, ruleInputs } from './businessRules';
import type { Store } from './ruleEvaluation';
import type { BillDefinition, BillEntity, BillControl, BillField, BillVersion } from './types';

export function FieldTitle({ field, control }: { field: BillField; control: BillControl }) {
  return (
    <span className="sm-bill-control-title" {...controlTitle(control)}>
      {control.title || field.name}
    </span>
  );
}

interface FieldProps {
  definition: BillDefinition;
  control: BillControl;
  field: BillField;
  entity: BillEntity;
  design?: boolean;
  cellProps?: HTMLAttributes<HTMLDivElement>;
  rowIndex?: number;
  editable: boolean;
  published?: BillVersion;
}

const textForValidation = (value: unknown) => (isEmpty(value) ? undefined : value);

function fieldRules(field: BillField, name: string, state: ReturnType<typeof fieldState>): Rule[] {
  const rules: Rule[] = [];
  if (state.required)
    rules.push({
      required: true,
      ...(field.type === 'TEXT' ? { transform: textForValidation } : {}),
      message: name + '不能为空',
    });
  if (field.type === 'TEXT') {
    const min = field.rules?.minLength ?? 0;
    const max = field.maxLength ?? 255;
    rules.push({
      transform: textForValidation,
      min,
      max,
      message: min ? `${name}需填写 ${min} 至 ${max} 个字符` : `${name}最多填写 ${max} 个字符`,
    });
  }
  if (isMultiple(field)) {
    const min = field.rules?.minCount ?? 0;
    const max = field.rules?.maxCount ?? 100;
    rules.push({
      type: 'array',
      min,
      max,
      message: min ? `${name}需选择 ${min} 至 ${max} 项` : `${name}最多选择 ${max} 项`,
    });
  }
  if (field.type === 'INTEGER' || field.type === 'DECIMAL') {
    // 不使用 precision 自动舍入。由用户修正精度越界，整数始终按十进制文本校验。
    rules.push({
      validator: async (_rule, value: unknown) => {
        if (value == null || value === '') return;
        const text = String(value);
        if (field.type === 'INTEGER') {
          if (
            !/^-?\d+$/.test(text) ||
            BigInt(text) < -9223372036854775808n ||
            BigInt(text) > 9223372036854775807n
          )
            throw new Error(name + '应为有效的整数');
          return;
        }
        const [whole = '', fraction = ''] = text.replace(/^-/, '').split('.');
        const precision = field.precision ?? 16;
        const scale = field.scale ?? 2;
        if (
          !/^-?\d+(\.\d+)?$/.test(text) ||
          fraction.length > scale ||
          whole.replace(/^0+/, '').length > precision - scale
        )
          throw new Error(`${name}最多允许 ${precision - scale} 位整数、${scale} 位小数`);
      },
    });
  }
  const temporal = field.type === 'DATE' || field.type === 'DATETIME';
  if (temporal || field.type === 'INTEGER' || field.type === 'DECIMAL')
    rules.push({
      validator: async (_rule, raw: unknown) => {
        if (isEmpty(raw)) return;
        if (field.type === 'DATETIME' && normalizeDateTimeText(String(raw))?.length !== 19)
          throw new Error(name + '应为精确到秒的日期时间');
        for (const [bounds, sign, message] of [
          [[field.rules?.min, state.lower], 1, temporal ? '不能早于' : '不能小于'],
          [[field.rules?.max, state.upper], -1, temporal ? '不能晚于' : '不能大于'],
        ] as const) {
          for (const bound of bounds) {
            if (!isEmpty(bound) && sign * compareField(field, String(raw), String(bound)) < 0)
              throw new Error(name + message + String(bound));
          }
        }
      },
    });
  return rules;
}

export function BillFieldItem({
  definition,
  control,
  field,
  entity,
  cellProps,
  design,
  rowIndex,
  editable,
  published,
}: FieldProps) {
  const inTable = rowIndex !== undefined;
  const label = control.title || field.name;
  const form = Form.useFormInstance();
  const resolution = useContext(ReferenceResolutionContext);
  const confirm = useContext(OperationConfirmContext);
  const rowPath = inTable ? ['entries', entity.key, rowIndex, 'values'] : ['values'];
  const rules = field.rules;
  const linked = [
    rules?.visibleWhen?.fieldId,
    rules?.requiredWhen?.fieldId,
    rules?.readOnlyWhen?.fieldId,
    rules?.filter?.fieldId,
    ...selectionIds(field),
    rules?.minFieldId,
    rules?.maxFieldId,
  ].filter(Boolean);
  const dependencies = linked.flatMap((id) => {
    const local = fieldKey(entity, id);
    if (local) return [[...rowPath, local]];
    const head = definition.entities[0] && fieldKey(definition.entities[0], id);
    return head ? [['values', head]] : [];
  });
  // 只订阅实际依赖的字段。Form.List 移动后用新行号重新取值，不把其他行的状态带过来。
  const business = useMemo(
    () => (design ? undefined : fieldRuleState(definition, field)),
    [definition, field, design],
  );
  function resolveState(
    head: Record<string, unknown>,
    row: Record<string, unknown>,
    entries: Store['entries'],
  ) {
    const resolved = business?.(head, row, entries) ?? fieldState(field, entity, row);
    if (!rules?.selection && !rules?.selectionInputs) return resolved;
    return {
      ...resolved,
      filterValue: selectionContext(definition, entity, field, head, row, !published),
    };
  }
  const state =
    Form.useWatch(
      (store) => {
        if (!linked.length && !business) return null;
        const row = inTable ? store.entries?.[entity.key]?.[rowIndex]?.values : store.values;
        return resolveState(store.values ?? {}, row ?? {}, store.entries ?? {});
      },
      { form, preserve: true },
    ) ??
    resolveState(
      form?.getFieldValue('values') ?? {},
      form?.getFieldValue(rowPath) ?? {},
      form?.getFieldValue('entries') ?? {},
    );
  const hidden = !design && state.hidden;
  const appearance = valueAppearance(control);
  const variant = inTable ? 'borderless' : 'underlined';
  const placeholder = control.placeholder ?? undefined;
  const date =
    field.type === 'DATE' || field.type === 'DATETIME'
      ? datePickerBinding(field.type === 'DATETIME')
      : undefined;
  const options = control.input;
  const presentation = options?.presentation;
  const alternate =
    field.type === 'BOOLEAN'
      ? presentation === 'switch' || presentation === 'checkbox'
      : isEnum(field) && presentation === 'inline';
  const bool = field.type === 'BOOLEAN' && !alternate;
  const affixes = { prefix: options?.prefix || undefined, suffix: options?.suffix || undefined };
  const props = {
    name: inTable ? [rowIndex, 'values', field.key] : ['values', field.key],
    ...appearance,
    tooltip: inTable ? undefined : (options?.help ?? undefined),
    hidden,
    required: !field.access && !hidden && state.required,
    dependencies: dependencies.length ? dependencies : undefined,
    rules:
      field.access || hidden || design || ('pending' in state && state.pending)
        ? []
        : fieldRules(field, inTable ? `第 ${rowIndex + 1} 行${label}` : label, state),
    getValueProps: date
      ? date.getValueProps
      : bool
        ? (value?: boolean | null) => ({ value: value == null ? undefined : String(value) })
        : undefined,
    normalize: date
      ? (value: Parameters<typeof date.normalize>[0]) => date.normalize(value) ?? null
      : bool
        ? (value?: string) => (value == null ? null : value === 'true')
        : undefined,
  };
  const input = { variant, placeholder, disabled: !editable || state.readOnly } as const;
  function originalReferenceRow() {
    const previous = resolution?.previous;
    if (!previous || field.target !== 'BILL') return;
    if (!inTable) return previous;
    // 明细行号会随重排而变化。复制行没有持久化标识，不能继承原行的停用引用。
    const rowId = form.getFieldValue(['entries', entity.key, rowIndex, 'id']);
    if (rowId) return previous.entries[entity.key]?.find((row) => row.id === rowId);
  }
  const editor = () => {
    if (isReference(field)) {
      const original = originalReferenceRow();
      const filterKey = fieldKey(entity, rules?.filter?.fieldId);
      const sameFilter = rules?.selectionInputs
        ? !!original &&
          JSON.stringify(
            selectionContext(
              definition,
              entity,
              field,
              resolution?.previous?.values ?? {},
              original.values,
              false,
            ),
          ) === JSON.stringify(state.filterValue)
        : !filterKey || original?.values[filterKey] === state.filterValue;
      return (
        <BillReferenceInput
          definition={definition}
          field={field}
          rowIndex={rowIndex}
          onConfirm={
            inTable || !confirm ? undefined : confirmEntryCarry(definition, field, form, confirm)
          }
          previous={sameFilter ? original : undefined}
          title={label}
          published={published}
          disabled={input.disabled}
          placeholder={placeholder}
          filterValue={state.filterValue}
          onResolved={
            resolution?.apply &&
            (field.target === 'BILL' ||
              definition.rules?.some((rule) => rule.enabled && ruleInputs(rule).has(field.id)) ||
              definition.entities.some((section) =>
                section.fields.some(
                  (item) =>
                    item.rules?.defaultSource === 'REFERENCE' &&
                    item.rules.defaultFieldId === field.id,
                ),
              ))
              ? (option) => resolution.apply?.(form, entity.key, field, option, rowIndex)
              : undefined
          }
        />
      );
    }
    if (alternate)
      return (
        <BillChoiceInput disabled={input.disabled} field={field} presentation={presentation} />
      );
    if (isEnum(field))
      return (
        <Select
          {...input}
          mode={isMultiple(field) ? 'multiple' : undefined}
          allowClear
          showSearch={{ optionFilterProp: 'label' }}
          classNames={{ content: 'sm-bill-value-text' }}
          options={field.options?.map((item) => ({ ...item, disabled: !!item.disabled }))}
        />
      );
    if (date)
      return (
        <BeijingDatePicker {...input} showTime={date.showTime} className="sm-edit-control-full" />
      );
    // 布尔字段保留“未填”，避免用户未确认就被保存为否。
    if (bool)
      return (
        <Select
          classNames={{ content: 'sm-bill-value-text' }}
          {...input}
          allowClear
          options={[
            { value: 'true', label: '是' },
            { value: 'false', label: '否' },
          ]}
        />
      );
    if (field.type === 'INTEGER' || field.type === 'DECIMAL')
      return (
        <InputNumber<string>
          {...input}
          stringMode
          {...affixes}
          controls={!!options?.step}
          step={options?.step ?? undefined}
          formatter={
            options?.groupDigits
              ? (raw, info) => {
                  if (info.userTyping) return info.input;
                  const [whole = '', fraction] = String(raw ?? '').split('.');
                  const grouped = whole.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
                  return fraction === undefined ? grouped : grouped + '.' + fraction;
                }
              : undefined
          }
          parser={options?.groupDigits ? (text) => text?.replaceAll(',', '') ?? '' : undefined}
          className="sm-edit-control-full"
        />
      );
    const count = options?.showCount
      ? {
          show: true,
          max: field.maxLength ?? 255,
          strategy: (value: string) => Array.from(value).length,
        }
      : undefined;
    if (control.multiline && !inTable) {
      const rows = options?.rows ?? 3;
      return (
        <Input.TextArea
          {...input}
          rows={rows}
          autoSize={options?.autoSize ? { minRows: rows } : false}
          count={count}
        />
      );
    }
    return <Input {...input} {...affixes} count={count} />;
  };
  if (inTable) return <Form.Item {...props}>{editor()}</Form.Item>;
  return (
    <FormFieldCell
      {...cellProps}
      hidden={hidden}
      columnSpan={control.columnSpan ?? undefined}
      fullWidth={control.fullWidth ?? undefined}
    >
      <Form.Item
        {...props}
        label={<FieldTitle field={field} control={control} />}
        className="sm-edit-field-content"
      >
        {editor()}
      </Form.Item>
    </FormFieldCell>
  );
}
