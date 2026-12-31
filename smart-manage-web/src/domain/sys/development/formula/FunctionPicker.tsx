import { Select } from 'antd';
import type { FormulaSignature, FormulaDefinition } from './types';
import { scalarLabel } from './types';

interface Props {
  functions: readonly FormulaSignature[];
  snapshot?: FormulaDefinition | null;
  value?: string;
  returnType?: string;
  disabled?: boolean;
  placeholder?: string;
  onChange: (item: FormulaSignature) => void;
}

export default function FunctionPicker({
  functions,
  snapshot,
  value,
  returnType,
  disabled,
  placeholder,
  onChange,
}: Props) {
  const options = new Map<string, { value: string; label: string; title: string }[]>();
  const detached =
    snapshot &&
    !functions.some(
      (item) => item.key === snapshot.key && item.formula?.digest === snapshot.digest,
    );
  const frozen = detached ? snapshot.key + '@' + snapshot.digest : undefined;
  if (frozen && snapshot)
    options.set('当前绑定', [
      {
        value: frozen,
        label: snapshot.name + ' · ' + snapshot.key + '（冻结版本）',
        title: snapshot.expression,
      },
    ]);
  for (const item of functions) {
    if (
      returnType &&
      returnType !== item.returnType &&
      !(returnType === 'DECIMAL' && item.returnType === 'INTEGER')
    )
      continue;
    const group = options.get(item.group) ?? [];
    group.push({
      value: item.key,
      label: item.name + ' · ' + item.key,
      title:
        item.name +
        '（' +
        item.parameters.map((parameter) => parameter.name).join('，') +
        '） → ' +
        scalarLabel(item.returnType) +
        (item.description ? ' · ' + item.description : ''),
    });
    options.set(item.group, group);
  }
  return (
    <Select
      aria-label={placeholder ?? '选择函数'}
      className="sm-edit-control-full"
      placeholder={placeholder ?? '选择函数'}
      disabled={disabled}
      value={frozen ?? value}
      showSearch={{ optionFilterProp: 'label' }}
      options={Array.from(options, ([label, items]) => ({ label, options: items }))}
      onChange={(key: string) => {
        const selected = functions.find((item) => item.key === key);
        if (selected) onChange(selected);
      }}
    />
  );
}
