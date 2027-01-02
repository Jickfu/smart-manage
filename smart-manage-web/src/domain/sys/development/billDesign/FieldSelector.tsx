import { Select, type SelectProps } from 'antd';

interface FieldChoice {
  value: string;
  label: string;
  path?: string;
  disabled?: boolean;
}

interface Props extends Pick<
  SelectProps<string>,
  'allowClear' | 'placeholder' | 'notFoundContent' | 'disabled' | 'onChange'
> {
  value?: string | null;
  options: FieldChoice[];
  'aria-label': string;
}

/** 配置中的稳定标识要保留到用户重新选择。空值表示尚未配置，失效的绑定不能显示成空白。 */
export default function FieldSelector({ value, options, ...props }: Props) {
  const missing = !!value && !options.some((item) => item.value === value);
  const paths = new Map<string, Set<string>>();
  const ambiguous = new Set<string>();
  for (const item of options) {
    const keys = paths.get(item.label) ?? new Set<string>();
    const key = item.path ?? item.value;
    if (keys.has(key)) ambiguous.add(item.label);
    keys.add(key);
    paths.set(item.label, keys);
  }
  function displayName({ value, label, path }: FieldChoice) {
    // 资料字段与系统属性可能同名且同编码（如 name），此时用稳定标识区分，编码仍可搜索。
    if (ambiguous.has(label)) return label + ' · ' + value;
    return paths.get(label)!.size > 1 ? label + ' · ' + (path ?? value) : label;
  }
  const choices = options.map((item) => ({
    value: item.value,
    label: displayName(item),
    path: item.path,
    disabled: item.disabled,
  }));
  if (missing)
    choices.unshift({ value, label: '已失效 · ' + value, disabled: true, path: undefined });
  return (
    <Select<string>
      {...props}
      value={value || undefined}
      showSearch={{ optionFilterProp: ['label', 'path', 'value'] }}
      popupMatchSelectWidth={320}
      status={missing ? 'warning' : undefined}
      options={choices}
    />
  );
}
