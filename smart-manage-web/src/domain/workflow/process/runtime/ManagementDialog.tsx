import { useLayoutEffect, useRef } from 'react';
import { Button, Form, Input } from 'antd';
import { useQueryClient } from '@tanstack/react-query';
import AppModal from '@/domain/common/component/AppModal';
import './runtime.css';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { FormFieldCell, FormFieldGrid } from '@/domain/common/page/edit/FormFieldLayout';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { runtimeApi, runtimeKeys } from './api';
import type { Administration, FlowInstance, FlowNotice, FlowTask } from './types';

type Target =
  | { action: Administration; record: FlowInstance }
  | { action: 'retry'; record: FlowNotice }
  | { action: 'reassign'; record: FlowTask };
interface Changes {
  reason: string;
  assignee?: { id: string; name: string };
}

const commands = {
  suspend: { title: '挂起流程', effect: '暂时停止流转和任务办理。' },
  resume: { title: '恢复流程', effect: '处理挂起原因后，从当前步骤继续办理。' },
  terminate: {
    title: '终止流程',
    effect: '关闭本轮所有未办任务，不产生审批意见。终止后本轮不可恢复。',
  },
  reassign: {
    title: '改派任务',
    effect: '只替换本次办理人。若实例已挂起，改派后还需核实并恢复流程。',
  },
  retry: {
    title: '重试投递',
    effect: '仅将这条站内消息重新加入投递队列，审批和业务动作保持原结果。',
  },
};

function AssigneeField() {
  const selector = useUserRefSelector({ title: '选择新办理人' });
  return (
    <EditFormFields
      maxColumns={1}
      fields={[
        {
          type: 'ref-selector',
          label: '新办理人',
          dataIndex: 'assignee',
          refSelector: selector,
          rules: [{ required: true, message: '请选择新办理人' }],
        },
      ]}
      editable
    />
  );
}

export default function ManagementDialog({
  target,
  onClose,
}: {
  target: Target;
  onClose: () => void;
}) {
  const [form] = Form.useForm<Changes>();
  const confirm = useOperationConfirm();
  const feedback = useOperationFeedback();
  const client = useQueryClient();
  const command = commands[target.action];
  const { id, version, number } = target.record;
  // 应用级二次确认可能比本窗口存活得更久，目标失效后不再发出旧命令。
  const active = useRef(false);
  useLayoutEffect(() => {
    active.current = true;
    return () => {
      active.current = false;
    };
  }, []);
  const pending = useCommandMutation({
    mutationFn: (values: Changes) => {
      const reason = values.reason.trim();
      if (target.action === 'retry') return runtimeApi.retryNotice({ id, version, reason });
      if (target.action === 'reassign') {
        if (!values.assignee?.id) throw new Error('请选择新办理人');
        return runtimeApi.reassign({ id, version, reason, userId: values.assignee.id });
      }
      return runtimeApi.manage(target.action, { id, version, reason });
    },
    successMessage: command.title + '成功',
    onSuccess: async () => {
      onClose();
      await client.invalidateQueries({ queryKey: runtimeKeys.all });
    },
  });
  const submit = (values: Changes) => {
    const scope =
      target.action === 'retry'
        ? `收件人：${target.record.recipientName || target.record.recipientId}`
        : target.action === 'reassign'
          ? `${target.record.nodeName} · ${target.record.assigneeName || '未分配'} → ${values.assignee?.name}`
          : `${target.record.currentNodeName || '流程'} · 第 ${target.record.round} 轮`;
    void confirm({
      type: target.action === 'terminate' ? 'destructive' : 'warning',
      title: command.title,
      description: `${number} · ${scope}。\n${command.effect}`,
      confirmText: command.title,
      onConfirm: () => {
        if (!active.current) {
          feedback.warning('操作已失效，请重新核对记录。');
          return;
        }
        return pending.mutateAsync(values);
      },
    });
  };
  return (
    <AppModal
      open
      title={command.title}
      width={480}
      bodyMode="fixed"
      onCancel={onClose}
      closeDisabled={pending.isPending}
      draggable
      footer={
        <>
          <Button disabled={pending.isPending} onClick={onClose}>
            取消
          </Button>
          <Button
            type="primary"
            danger={target.action === 'terminate'}
            loading={pending.isPending}
            onClick={() => form.submit()}
          >
            确定
          </Button>
        </>
      }
    >
      <Form
        form={form}
        disabled={pending.isPending}
        layout="vertical"
        variant="underlined"
        className="sm-edit-form sm-workflow-command-form"
        onFinish={submit}
      >
        {target.action === 'reassign' && <AssigneeField />}
        <FormFieldGrid maxColumns={1}>
          <FormFieldCell>
            <Form.Item
              name="reason"
              label="操作原因"
              className="sm-edit-field-content"
              rules={[{ required: true, whitespace: true, message: '请填写操作原因' }]}
            >
              <Input.TextArea variant="underlined" rows={4} maxLength={500} />
            </Form.Item>
          </FormFieldCell>
        </FormFieldGrid>
      </Form>
    </AppModal>
  );
}
