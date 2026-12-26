import { Form } from 'antd';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import type { IntegerRule } from './types';

interface RestoreDefaultProps {
  rule?: IntegerRule;
  onRestore: () => void;
}

/** 数字和注册策略各自恢复表单值。程序化填充不会触发 onValuesChange，需主动纳入脏数据保护。 */
export function RestoreDefault({ rule, onRestore }: RestoreDefaultProps) {
  const form = Form.useFormInstance();
  const confirm = useOperationConfirm();
  const defaultText = rule ? `${rule.defaultValue} ${rule.unit}` : '关闭注册';
  return (
    <EditSectionActionButton
      onClick={() =>
        void confirm({
          type: 'warning',
          title: '确认恢复默认值？',
          description: `当前输入将替换为“${defaultText}”，保存后生效。`,
          confirmText: '恢复默认值',
          onConfirm: () => {
            if (rule) {
              form.setFieldValue('value', rule.defaultValue);
            } else {
              form.setFieldsValue({
                registrationMode: 'DISABLED',
                registrationOrganization: null,
                registrationPosition: '',
              });
            }
            onRestore();
          },
        })
      }
    >
      恢复默认值
    </EditSectionActionButton>
  );
}
