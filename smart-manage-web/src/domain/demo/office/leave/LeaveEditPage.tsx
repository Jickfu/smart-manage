import { useMemo, useRef, useState } from 'react';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { useBillConversion } from '@/domain/sys/development/billConversion/runtime/useBillConversion';
import { invalidateRelatedBills } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { beijingNow } from '@/domain/common/component/beijingTime';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import EditPage from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { createOrgChangeError, useOfficeAccess } from '../common/useOfficeAccess';
import { OperationType } from '@/domain/common/page/types';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { generateUUID } from '@/utils';
import { leaveApi } from './api';
import { leaveCreateFields, leaveFields } from './fields';
import { leaveAccess } from './permissions';
import { leaveQueryKeys } from './queryKeys';
import { useUserStore } from '@/stores/user';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';

export default function LeaveEditPage(props: PageComponentProps) {
  const client = useQueryClient();
  const adding = props.operationType === OperationType.ADDNEW;
  const [clientKey] = useState(generateUUID);
  const user = useUserStore((state) => state.userInfo);
  const access = useOfficeAccess(leaveAccess, adding ? 'create' : 'detail');
  const currentOrg = user?.currentOrgId;
  const [openingOrg] = useState(currentOrg);
  const submitIntent = useRef({ content: '', requestId: '' });
  const [today] = useState(() => beijingNow().format('YYYY-MM-DD'));
  const [revision, setRevision] = useState(0);
  const { afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    () => [leaveQueryKeys.all, ['workflow']],
    access.canView,
  );
  const query = useQuery({
    queryKey: leaveQueryKeys.detail(props.billId),
    queryFn: () => leaveApi.detail(props.billId!),
    enabled: !adding && access.canView && Boolean(props.billId) && props.active,
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(query.data);
  const detail = adding ? undefined : snapshot.data;
  const canEdit =
    access.allowed &&
    access.canWrite &&
    (adding ||
      (Boolean(user) &&
        user?.id === detail?.applicantId &&
        isStandardBillEditable(query.data?.billStatus)));
  const attachments = useEditAttachments(
    { resourceType: 'demo.office.leave', initialAttachments: detail?.attachments },
    () => {
      snapshot.capture();
      setRevision((value) => value + 1);
    },
  );
  const initialValues = useMemo(
    () =>
      detail
        ? {
            ...detail,
            billStatusName: standardBillStatusCatalog.require(detail.billStatus).label,
          }
        : {
            clientKey,
            bizDate: today,
            leaveType: 'PERSONAL',
            days: 1,
            orgName: user?.currentOrgName,
            applicantName: user?.name,
          },
    [detail, clientKey, today, user?.currentOrgName, user?.name],
  );
  const persist = async (values: Record<string, unknown>, submit: boolean) => {
    const command = {
      bizDate: values.bizDate,
      leaveType: values.leaveType,
      days: values.days,
      reason: values.reason,
      startTime: values.startTime,
      endTime: values.endTime,
      attachmentIds: values.attachmentIds,
      attachmentUploadSessions: values.attachmentUploadSessions,
      id: props.billId,
      version: detail?.version,
      expectedOrgId: adding ? openingOrg : undefined,
      clientKey: detail?.clientKey ?? clientKey,
    };
    // 同一次提交失败重试复用标识；撤回/拒绝后新轮次的版本和内容变化必须生成新标识。
    const content = JSON.stringify(command);
    if (submit && submitIntent.current.content !== content)
      submitIntent.current = { content, requestId: generateUUID() };
    return submit
      ? leaveApi.submit({ ...command, requestId: submitIntent.current.requestId })
      : leaveApi.save(command);
  };
  const save = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, false),
    onSuccess: (id) => {
      if (!adding) invalidateRelatedBills(client);
      return afterSave(id, '请假申请已保存');
    },
  });
  const submit = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, true),
    onSuccess: (id) => {
      if (!adding) invalidateRelatedBills(client);
      return afterSave(id, '请假申请已提交', OperationType.VIEW);
    },
  });
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: 'demo.office.leave',
    active: props.active,
    canRead: !adding && access.canView && !getBlockingQueryError(query),
    record: query.data,
    loadHistory: leaveApi.workflowRounds,
    onReturn: () => {
      if (query.isEnabled) void query.refetch();
    },
  });
  const conversion = useBillConversion({
    objectKey: 'demo.office.leave',
    record: detail,
    active: props.active,
    canRead:
      !!detail &&
      currentOrg === openingOrg &&
      detail.orgId === currentOrg &&
      access.canView &&
      access.can(leaveAccess.permissions.list) &&
      !getBlockingQueryError(query),
    pushBlocked: snapshot.editing || attachments.uploading || query.isFetching,
  });
  if (savedWithoutDetail) return null;
  const orgChanged = adding && currentOrg !== openingOrg;
  return (
    <>
      <div className="sm-bill-origin" hidden={Boolean(history.view)}>
        <EditPage
          title="请假申请"
          access={leaveAccess}
          operationType={
            props.operationType === OperationType.VIEW &&
            canEdit &&
            isStandardBillEditable(detail?.billStatus) &&
            (detail?.lastOutcome === 'WITHDRAWN' ||
              detail?.lastOutcome === 'REJECTED' ||
              detail?.lastOutcome === 'TERMINATED')
              ? OperationType.EDIT
              : (props.operationType ?? OperationType.EDIT)
          }
          editable={canEdit}
          snapshot={snapshot}
          saveBlocked={attachments.uploading}
          initialValues={initialValues}
          loading={access.loading || isInitialQueryPending(query)}
          error={
            access.error ?? (orgChanged ? createOrgChangeError() : getBlockingQueryError(query))
          }
          onRetry={
            orgChanged
              ? undefined
              : () => {
                  if (access.error) void access.refetch();
                  else if (query.isEnabled) void query.refetch();
                }
          }
          saving={save.isPending || submit.isPending}
          onSave={async (values) => {
            await save.mutateAsync(values);
          }}
          onSubmit={async (values) => {
            await submit.mutateAsync(values);
          }}
          onExit={exit}
          closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
          dirtyRevision={revision}
          transformValues={attachments.withValues}
          headerActions={[
            { builtin: 'save' },
            { builtin: 'submit' },
            ...conversion.actions,
            ...history.actions,
            { builtin: 'exit' },
          ]}
          sections={[
            {
              key: 'basic',
              label: '基本信息',
              content: (editable) => (
                <EditFormFields
                  fields={adding ? leaveCreateFields : leaveFields}
                  editable={editable}
                />
              ),
            },
            {
              key: 'attachments',
              label: '附件',
              content: (editable) => (
                <BusinessAttachmentPanel
                  resourceType="demo.office.leave"
                  attachments={attachments.attachments}
                  retainedAttachmentIds={detail?.retainedAttachmentIds}
                  editable={editable && access.can(leaveAccess.permissions.save)}
                  onChange={attachments.update}
                  onUploadingChange={attachments.setUploading}
                />
              ),
            },
          ]}
        />
      </div>
      {history.view}
      {history.dialog}
      {conversion.dialog}
    </>
  );
}
