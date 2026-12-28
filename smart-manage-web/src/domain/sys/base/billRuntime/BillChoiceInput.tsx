import { Button, Checkbox, Radio, Space, Switch } from 'antd';
import { isMultiple } from './billValues';
import type { BillField, BillInputOptions } from './types';

interface Props {
  field: BillField;
  presentation: BillInputOptions['presentation'];
  value?: boolean | string | string[] | null;
  onChange?: (next: boolean | string | string[] | null) => void;
  id?: string;
  disabled: boolean;
}

/** 切换控件不改变数据的三态语义。未确认的布尔值仍为 null，用户可显式选否或清空。 */
export default function BillChoiceInput({
  field,
  presentation,
  value,
  onChange,
  id,
  disabled,
}: Props) {
  const input = { disabled, id, 'aria-label': field.name };
  if (field.type === 'BOOLEAN') {
    const checked = value === true;
    return (
      <Space size="small">
        {presentation === 'switch' ? (
          <Switch {...input} checked={checked} onChange={onChange} />
        ) : (
          <Checkbox
            {...input}
            indeterminate={value == null}
            checked={checked}
            onChange={(event) => onChange?.(event.target.checked)}
          />
        )}
        <span>{value == null ? '未选择' : checked ? '是' : '否'}</span>
        {!disabled && value != null && (
          <Button type="link" size="small" onClick={() => onChange?.(null)}>
            清空
          </Button>
        )}
        {!disabled && value == null && (
          <Button type="link" size="small" onClick={() => onChange?.(false)}>
            选否
          </Button>
        )}
      </Space>
    );
  }
  const options = field.options?.map((option) => ({ ...option, disabled: !!option.disabled }));
  if (isMultiple(field))
    return (
      <Checkbox.Group
        {...input}
        value={Array.isArray(value) ? value : []}
        options={options}
        onChange={onChange}
      />
    );
  return (
    <Space wrap size="small">
      <Radio.Group
        {...input}
        value={value}
        options={options}
        onChange={(event) => onChange?.(event.target.value)}
      />
      {!disabled && value != null && (
        <Button type="link" size="small" onClick={() => onChange?.(null)}>
          清空
        </Button>
      )}
    </Space>
  );
}
