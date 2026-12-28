import { Input, InputNumber, Select, Switch } from 'antd';
import { isEnum } from '../billRuntime/billValues';
import type { BillField, BillControl, BillInputOptions } from '../billRuntime/types';
import Property from './Property';

interface Props {
  field: BillField;
  node: BillControl;
  inTable: boolean;
  update: (input: BillInputOptions) => void;
}

/** 展示参数随控件保存，输入项的显示格式不影响计算、比较与入库值。 */
export default function InputSettings({ field, node, inTable, update }: Props) {
  const options = node.input ?? {};
  const patch = (changes: BillInputOptions) => update({ ...options, ...changes });
  const numeric = field.type === 'INTEGER' || field.type === 'DECIMAL';
  const text = field.type === 'TEXT';
  const choices = [{ value: 'select', label: '下拉选择' }];
  if (field.type === 'BOOLEAN')
    choices.push({ value: 'checkbox', label: '勾选框' }, { value: 'switch', label: '开关' });
  if (isEnum(field))
    choices.push({ value: 'inline', label: field.type === 'ENUM' ? '平铺单选' : '平铺多选' });
  return (
    <>
      {!inTable && (
        <Property title="帮助信息">
          <Input
            maxLength={300}
            value={options.help ?? ''}
            onChange={(event) => patch({ help: event.target.value || null })}
          />
        </Property>
      )}
      {choices.length > 1 && (
        <Property title="展示方式">
          <Select
            value={options.presentation ?? 'select'}
            options={choices}
            onChange={(presentation) => patch({ presentation })}
          />
        </Property>
      )}
      {text && node.multiline && (
        <>
          <Property title="显示行数">
            <InputNumber
              precision={0}
              min={1}
              max={20}
              value={options.rows ?? 3}
              onChange={(rows) => patch({ rows })}
            />
          </Property>
          <Property title="自动高度">
            <Switch
              size="small"
              checked={!!options.autoSize}
              onChange={(autoSize) => patch({ autoSize })}
            />
          </Property>
        </>
      )}
      {text && (
        <Property title="字数统计">
          <Switch
            size="small"
            checked={!!options.showCount}
            onChange={(showCount) => patch({ showCount })}
          />
        </Property>
      )}
      {(numeric || (text && !node.multiline)) && (
        <>
          <Property title="显示前缀">
            <Input
              maxLength={20}
              value={options.prefix ?? ''}
              onChange={(event) => patch({ prefix: event.target.value || null })}
            />
          </Property>
          <Property title="显示后缀">
            <Input
              maxLength={20}
              value={options.suffix ?? ''}
              onChange={(event) => patch({ suffix: event.target.value || null })}
            />
          </Property>
        </>
      )}
      {numeric && (
        <>
          <Property title="千分位">
            <Switch
              size="small"
              checked={!!options.groupDigits}
              onChange={(groupDigits) => patch({ groupDigits })}
            />
          </Property>
          <Property title="增减步长">
            <InputNumber<string>
              stringMode
              controls={false}
              precision={field.type === 'INTEGER' ? 0 : (field.scale ?? 2)}
              placeholder="不显示增减"
              value={options.step ?? undefined}
              onChange={(step) => patch({ step })}
            />
          </Property>
        </>
      )}
    </>
  );
}
