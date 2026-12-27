import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { useMemo } from 'react';
import EditPage from '@/domain/common/page/edit/EditPage';
import { editFormSection } from '@/domain/common/page/edit/editPageSection';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useEmailReceipt } from './useEmailReceipt';
import { useUserRefSelector } from '@/domain/sys/base/user/refSelector/useUserRefSelector';
import { useEmailAccountRefSelector } from './refSelector/useEmailAccountRefSelector';
import { composeAccess } from './permissions';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';

const EmailComposePage = (props: PageComponentProps) => {
  const feedback = useOperationFeedback();
  const initialValues = useMemo(() => ({ toUsers: [], ccUsers: [], bccUsers: [] }), []);
  const confirmOperation = useOperationConfirm();
  const accountSelector = useEmailAccountRefSelector();
  const recipientSelector = useUserRefSelector({
    multiple: true,
    includeUnassigned: true,
    title: '选择收件人',
  });
  const ccSelector = useUserRefSelector({
    multiple: true,
    includeUnassigned: true,
    title: '选择抄送人',
  });
  const bccSelector = useUserRefSelector({
    multiple: true,
    includeUnassigned: true,
    title: '选择密送人',
  });
  const fields = useMemo<EditField[]>(
    () => [
      {
        label: '发信账号',
        dataIndex: 'account',
        type: 'ref-selector',
        refSelector: accountSelector,
        placeholder: '留空时使用全局默认账号',
      },
      {
        label: '收件人',
        dataIndex: 'toUsers',
        type: 'ref-selector',
        refSelector: recipientSelector,
        rules: [{ required: true, message: '请选择收件人' }],
        fullWidth: true,
      },
      {
        label: '抄送',
        dataIndex: 'ccUsers',
        type: 'ref-selector',
        refSelector: ccSelector,
        fullWidth: true,
      },
      {
        label: '密送',
        dataIndex: 'bccUsers',
        type: 'ref-selector',
        refSelector: bccSelector,
        fullWidth: true,
      },
      {
        label: '主题',
        dataIndex: 'subject',
        type: 'text',
        rules: [{ required: true, max: 300 }],
        fullWidth: true,
      },
      {
        label: 'HTML 正文',
        dataIndex: 'htmlBody',
        type: 'textarea',
        rules: [{ required: true, max: 200000 }],
        fullWidth: true,
      },
      { label: '纯文本正文', dataIndex: 'textBody', type: 'textarea', fullWidth: true },
    ],
    [accountSelector, bccSelector, ccSelector, recipientSelector],
  );
  const receipt = useEmailReceipt('compose');
  const handleSend = async (values: Record<string, unknown>) => {
    const ids = (key: string) =>
      Array.from(
        new Set(((values[key] ?? []) as { id: string }[]).map((recipient) => recipient.id)),
      );
    const toUserIds = ids('toUsers');
    const ccUserIds = ids('ccUsers');
    const bccUserIds = ids('bccUsers');
    const all = [...toUserIds, ...ccUserIds, ...bccUserIds];
    if (new Set(all).size !== all.length) {
      feedback.warning('收件人、抄送和密送不能包含同一用户');
      return false;
    }
    if (all.length > 50) {
      feedback.warning('单封邮件最多选择 50 个收件人');
      return false;
    }
    const confirmed = await confirmOperation({
      type: 'normal',
      title: receipt.pending
        ? '按原请求重试？'
        : receipt.taskId
          ? '确认再发送一封邮件？'
          : '确认提交正式邮件？',
      description: receipt.pending
        ? '请保持原邮件内容不变。若原请求已入队，将返回同一任务。'
        : '本次共 ' + all.length + ' 位收件人。提交后内容不可修改，系统将使用持久化队列发送。',
      confirmText: receipt.pending ? '按原请求重试' : '提交',
    });
    if (!confirmed) return false;
    return receipt.submit(undefined, {
      accountId: (values.account as { id: string } | undefined)?.id,
      toUserIds,
      ccUserIds,
      bccUserIds,
      subject: values.subject,
      htmlBody: values.htmlBody,
      textBody: values.textBody,
    });
  };
  return (
    <EditPage
      access={composeAccess}
      title="发送邮件"
      sections={[editFormSection('basic', '基本信息', fields)]}
      initialValues={initialValues}
      operationType={OperationType.EDIT}
      onSave={handleSend}
      notice={receipt.notice}
      saveLabel={receipt.pending ? '按原请求重试' : receipt.taskId ? '再发一封' : '发送'}
      saving={receipt.isPending}
      closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
    />
  );
};
export default EmailComposePage;
