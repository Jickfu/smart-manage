import InfoCircleOutlined from '@ant-design/icons/InfoCircleOutlined';
import { Input, Select, Tooltip } from 'antd';
import { BeijingDatePicker } from '@/domain/common/component/BeijingDatePicker';
import { datePickerBinding } from '@/domain/common/page/edit/dateFormValue';
import { constantLabel, type FieldChoice } from './model';

interface Props {
  field?: FieldChoice;
  label: string;
  value?: string;
  disabled?: boolean;
  usage: 'condition' | 'sample' | 'detailSample';
  onChange: (value: string) => void;
}

/** 单据条件和匹配样例都传原始字符串，包括布尔编码和高精度十进制数。 */
export function ConditionValueInput({
  field,
  label,
  value = '',
  disabled,
  usage,
  onChange,
}: Props) {
  const props = {
    'aria-label': label,
    className: 'sm-edit-control-full',
    disabled,
    variant: usage === 'detailSample' ? 'borderless' : 'underlined',
  } as const;
  const hint = field?.hint;
  if (hint?.kind === 'ENUM' || hint?.kind === 'BOOLEAN') {
    return (
      <Select
        {...props}
        allowClear={{ label: '清空' + label }}
        placeholder="请选择"
        showSearch={hint.kind === 'ENUM' && { optionFilterProp: ['label', 'value'] }}
        options={hint.options}
        value={value || undefined}
        labelRender={({ value: code }) => constantLabel(hint, String(code))}
        onChange={(next) => onChange(next ?? '')}
      />
    );
  }
  if (hint?.kind === 'DATE' || hint?.kind === 'DATETIME') {
    const picker = datePickerBinding(hint.kind === 'DATETIME');
    const date = picker.getValueProps(value).value;
    // 旧规则允许任意文本。非标准日期保留原值，清空后可重新选择日期。
    if (date && !date.isValid()) {
      return (
        <Input
          {...props}
          allowClear
          status="warning"
          title="原值不是标准日期，清空后可重新选择"
          value={value}
          onChange={(event) => onChange(event.target.value)}
        />
      );
    }
    return (
      <BeijingDatePicker
        {...props}
        value={date ?? null}
        showTime={picker.showTime}
        placeholder={picker.showTime ? '选择日期时间' : '选择日期'}
        onChange={(next) => onChange(picker.normalize(next) ?? '')}
      />
    );
  }
  const reference = hint?.kind === 'REFERENCE';
  const referenceHint =
    usage === 'condition'
      ? '固定本地 ID 的流程条件无法随应用方案交付，建议改用字段比较'
      : '请填写当前环境的本地 ID';
  const placeholder = field?.type === 'NUMBER' ? '输入数值' : '输入文本';
  return (
    <Input
      {...props}
      placeholder={reference ? '输入本地 ID' : placeholder}
      value={value}
      suffix={
        reference && (
          <Tooltip title={referenceHint}>
            <InfoCircleOutlined aria-label={referenceHint} />
          </Tooltip>
        )
      }
      onChange={(event) => onChange(event.target.value)}
    />
  );
}
