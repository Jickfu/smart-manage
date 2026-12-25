import { useId } from 'react';
import { Form, Input } from 'antd';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import type { FlowNode } from './types';

const notifications = [
  { field: 'enterMessage', label: '进入节点时' },
  { field: 'leaveMessage', label: '离开节点时' },
] as const;

interface Props {
  node: FlowNode;
  disabled: boolean;
  update: (patch: Partial<FlowNode>) => void;
}

export function NodeMessages({ node, disabled, update }: Props) {
  const prefix = useId();
  if (node.type !== 'approval' && node.type !== 'manual') return null;
  return (
    <Form layout="vertical" variant="underlined" className="sm-edit-form" disabled={disabled}>
      <FormFieldGrid>
        {notifications.map(({ field, label }) => (
          <FormFieldCell key={field}>
            <Form.Item className="sm-edit-field-content" label={label} htmlFor={prefix + field}>
              <Input.TextArea
                id={prefix + field}
                rows={2}
                maxLength={2000}
                placeholder="选填，留空不通知"
                value={node[field] ?? ''}
                onChange={(event) => {
                  const message = event.target.value;
                  update({ [field]: message.trim() ? message : undefined });
                }}
              />
            </Form.Item>
          </FormFieldCell>
        ))}
      </FormFieldGrid>
    </Form>
  );
}
