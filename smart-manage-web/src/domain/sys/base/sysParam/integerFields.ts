import type { EditField } from '@/domain/common/page/edit/EditPage';
import type { IntegerRule } from './types';

export function integerFields(rule: IntegerRule): EditField[] {
  const range = `${rule.zeroDisables ? '0（关闭）或 ' : ''}${rule.minimum}～${rule.maximum}`;
  return [
    {
      label: '参数值',
      dataIndex: 'value',
      type: 'number',
      step: 1,
      placeholder: rule.blankUsesDefault ? '留空使用默认值' : '请输入整数',
      rules: [
        {
          validator: async (_rule, value?: number | null) => {
            if (value == null && rule.blankUsesDefault) return;
            if (rule.zeroDisables && value === 0) return;
            if (
              value == null ||
              !Number.isInteger(value) ||
              value < rule.minimum ||
              value > rule.maximum
            ) {
              throw new Error(`请输入 ${range} 的整数`);
            }
          },
        },
      ],
    },
    { label: '单位', dataIndex: 'unit', type: 'custom', content: rule.unit },
    { label: '默认值', dataIndex: 'defaultValue', type: 'custom', content: rule.defaultValue },
    { label: '允许范围', dataIndex: 'range', type: 'custom', content: range },
  ];
}
