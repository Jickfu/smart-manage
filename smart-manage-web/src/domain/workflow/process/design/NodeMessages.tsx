import { useId, useLayoutEffect, useRef, type ComponentRef } from 'react';
import { Checkbox, Form, Input, Select } from 'antd';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { noticeVariables } from './model';
import type { FlowModel, FlowNode } from './types';

const notifications = [
  { field: 'enterMessage', label: '进入节点时' },
  { field: 'leaveMessage', label: '离开节点时' },
] as const;

interface Props {
  node: FlowNode;
  model: FlowModel;
  disabled: boolean;
  update: (patch: Partial<FlowNode>) => void;
}

interface FieldProps extends Props {
  field: 'message' | 'enterMessage' | 'leaveMessage';
  label: string;
}

export function MessageField({ node, model, disabled, update, field, label }: FieldProps) {
  const id = useId();
  const administrator = useUserStore(selectIsAdministrator);
  const feedback = useOperationFeedback();
  const editor = useRef<ComponentRef<typeof Input.TextArea>>(null);
  const caret = useRef<number | null>(null);
  const template = `${field}Template` as const;
  const enabled = !!node[template];
  const required = field === 'message';
  const content = node[field] ?? '';
  const options = noticeVariables(model).map((variable) => ({
    value: variable.key,
    label: variable.name ? variable.name + ' · ' + variable.key : variable.key,
  }));

  // 选变量时文本框会失焦，等受控正文更新后再将光标放在插入的占位符之后。
  useLayoutEffect(() => {
    if (caret.current === null) return;
    const input = editor.current?.nativeElement;
    if (input instanceof HTMLTextAreaElement) {
      input.focus();
      input.setSelectionRange(caret.current, caret.current);
    }
    caret.current = null;
  });
  function insert(key: string) {
    const input = editor.current?.nativeElement;
    if (!(input instanceof HTMLTextAreaElement)) return;
    const start = input.selectionStart;
    const token = '${' + key + '}';
    const next = content.slice(0, start) + token + content.slice(input.selectionEnd);
    if (next.length > 2000) {
      feedback.warning('插入变量后消息正文将超过2000个字符');
      return;
    }
    caret.current = start + token.length;
    update({ [field]: next });
  }
  return (
    <FormFieldCell>
      <Form.Item
        className="sm-edit-field-content"
        label={label}
        htmlFor={id}
        required={required}
        tooltip="仅管理员可启用变量。请在流程变量表中勾选“可用于通知”，人员变量不可选。启用后按变量编码替换正文，未赋值显示“未填写”，超出2000个字符显示省略号。"
      >
        <Input.TextArea
          ref={editor}
          id={id}
          aria-label={label}
          rows={required ? 5 : 2}
          maxLength={2000}
          placeholder={required ? undefined : '选填，留空不通知'}
          value={content}
          onChange={(event) => {
            const message = event.target.value;
            update({ [field]: required || message.trim() ? message : undefined });
          }}
        />
        <div className="sm-wf-notice-actions">
          <Checkbox
            aria-label={label + '启用变量'}
            checked={enabled}
            disabled={disabled || !administrator}
            onChange={(event) => update({ [template]: event.target.checked || undefined })}
          >
            启用变量
          </Checkbox>
          {enabled && !disabled && administrator && (
            <Select
              aria-label={label + '插入变量'}
              placeholder="插入变量"
              value={null}
              showSearch={{ optionFilterProp: 'label' }}
              popupMatchSelectWidth={260}
              notFoundContent="请检查流程变量的“可用于通知”选项"
              options={options}
              onChange={insert}
            />
          )}
        </div>
        {enabled && required && <p className="sm-wf-hint">无权查看单据的收件人也能看到变量值。</p>}
      </Form.Item>
    </FormFieldCell>
  );
}

export function NodeMessages(props: Props) {
  const { node, disabled } = props;
  if (node.type !== 'approval' && node.type !== 'manual') return null;
  return (
    <Form layout="vertical" variant="underlined" className="sm-edit-form" disabled={disabled}>
      <FormFieldGrid>
        {notifications.map(({ field, label }) => (
          <MessageField key={field} field={field} label={label} {...props} />
        ))}
      </FormFieldGrid>
    </Form>
  );
}
