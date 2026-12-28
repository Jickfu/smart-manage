import { useMemo, useRef, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import { beijingNow } from '@/domain/common/component/beijingTime';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import { OperationType } from '@/domain/common/page/types';
import type { PageComponentProps } from '@/domain/common/page/types';
import EditPage from '@/domain/common/page/edit/EditPage';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useUserStore } from '@/stores/user';
import { useWorkbenchStore } from '@/stores/workbench';
import { generateUUID } from '@/utils';
import { componentKeys } from '../../componentKeys';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { createOrgChangeError, useOfficeAccess } from '../common/useOfficeAccess';
import '../common/office.css';
import { expenseAccess } from '../expense/permissions';
import { travelAccess } from './permissions';
import { travelApi } from './api';
import type { OfficeKind } from './api';
import { useTravelSections } from './useTravelSections';

export default function OfficeEdit(props: PageComponentProps & { kind: OfficeKind }) {
  const { kind, active, billId } = props;
  const expense = kind === 'expense';
  const access = expense ? expenseAccess : travelAccess;
  const isAddNew = props.operationType === OperationType.ADDNEW;
  const permission = useOfficeAccess(access, isAddNew ? 'create' : 'detail');
  const { afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    () => [['demo', kind], ['workflow']],
    permission.canView,
  );
  const [clientKey] = useState(generateUUID);
  const [bizDate] = useState(() => beijingNow().format('YYYY-MM-DD'));
  const user = useUserStore((state) => state.userInfo);
  const currentOrg = user?.currentOrgId;
  const [openingOrg] = useState(currentOrg);
  const [revision, setRevision] = useState(0);
  const intent = useRef({ payload: '', requestId: '' });
  const query = useQuery({
    queryKey: ['demo', kind, billId],
    queryFn: () => travelApi.detail(kind, billId!),
    enabled: active && !isAddNew && permission.canView && Boolean(billId),
    meta: { errorPresentation: 'local-initial' },
  });
  const snapshot = useEditSnapshot(query.data);
  const detail = isAddNew ? undefined : snapshot.data;
  const canEdit =
    permission.allowed &&
    permission.canWrite &&
    (isAddNew ? !expense : isStandardBillEditable(query.data?.billStatus)) &&
    (expense || isAddNew || (Boolean(user) && user?.id === detail?.applicantId));
  // 目标单的列表权限、详情权限和数据范围分别生效，查看原单不授予报销访问权。
  const canReadTravel =
    !expense && !isAddNew && permission.canView && !getBlockingQueryError(query);
  const source = canReadTravel ? query.data : undefined;
  // 业务服务在流程节点上生成草稿，后续驳回或撤回也不会撤销它。按原单和轮次共同定位。
  const hasRound = Boolean(source?.currentInstanceId);
  const targetAccess = usePermissionAccess(hasRound ? expenseAccess.prefix : undefined);
  const canOpen =
    hasRound &&
    targetAccess.can(expenseAccess.permissions.list) &&
    targetAccess.can(expenseAccess.permissions.detail);
  const draft = useQuery({
    queryKey: ['demo', 'expense', 'by-source', source?.id, source?.currentInstanceId],
    queryFn: () =>
      travelApi.list('expense', {
        sourceId: source!.id,
        sourceInstanceId: source!.currentInstanceId,
        pageNum: 1,
        pageSize: 1,
      }),
    enabled: active && canOpen,
  });
  const result =
    canOpen && !draft.error
      ? draft.data?.records.find(
          (row) =>
            row.sourceInstanceId === source?.currentInstanceId && row.sourceId === source?.id,
        )
      : undefined;
  const attachments = useEditAttachments(
    expense
      ? { resourceType: 'demo.office.expense', initialAttachments: detail?.attachments }
      : undefined,
    () => {
      snapshot.capture();
      setRevision((current) => current + 1);
    },
  );
  const initialValues = useMemo(
    () =>
      detail
        ? { ...detail, billStatusName: standardBillStatusCatalog.require(detail.billStatus).label }
        : {
            bizDate,
            entries: [{ costDate: bizDate }],
            orgName: user?.currentOrgName,
            applicantName: user?.name,
          },
    [detail, bizDate, user?.currentOrgName, user?.name],
  );
  const persist = (values: Record<string, unknown>, submit: boolean) => {
    const identity = { id: billId, version: detail?.version };
    // 报销行程来自本轮出差申请快照，页面不回传也不允许编辑。
    const form = expense
      ? {
          ...identity,
          entries: values.entries,
          attachmentIds: values.attachmentIds,
          attachmentUploadSessions: values.attachmentUploadSessions,
        }
      : {
          ...identity,
          clientKey: detail?.clientKey ?? clientKey,
          expectedOrgId: isAddNew ? openingOrg : undefined,
          bizDate: values.bizDate,
          departure: values.departure,
          destination: values.destination,
          startDate: values.startDate,
          endDate: values.endDate,
          reason: values.reason,
          entries: values.entries,
        };
    if (!submit) return travelApi.save(kind, form);
    const payload = JSON.stringify(form);
    if (intent.current.payload !== payload) intent.current = { payload, requestId: generateUUID() };
    return travelApi.submit({ ...form, requestId: intent.current.requestId });
  };
  const save = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, false),
    onSuccess: (id) => afterSave(id),
  });
  const submit = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, true),
    onSuccess: (id) => afterSave(id, '出差申请已提交', OperationType.VIEW),
  });
  const sections = useTravelSections(expense, isAddNew);
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: 'demo.office.travel',
    active,
    canRead: canReadTravel,
    record: source,
    loadHistory: travelApi.rounds,
    onReturn: () => {
      if (query.isEnabled) void query.refetch();
      // 查看审批期间，同一轮次可能新生成草稿，单独刷新原单不会使已缓存的空结果失效。
      if (draft.isEnabled) void draft.refetch();
    },
  });
  if (savedWithoutDetail) return null;
  const orgChanged = isAddNew && openingOrg !== currentOrg;
  return (
    <>
      <div className="sm-office-origin" hidden={Boolean(history.view)}>
        <EditPage
          title={expense ? '差旅报销单' : '出差申请'}
          access={access}
          snapshot={snapshot}
          initialValues={initialValues}
          operationType={
            props.operationType === OperationType.VIEW &&
            canEdit &&
            detail?.lastOutcome &&
            isStandardBillEditable(detail.billStatus)
              ? OperationType.EDIT
              : (props.operationType ?? OperationType.EDIT)
          }
          editable={canEdit}
          error={
            permission.error ?? (orgChanged ? createOrgChangeError() : getBlockingQueryError(query))
          }
          onRetry={
            orgChanged
              ? undefined
              : () => {
                  if (permission.error) void permission.refetch();
                  else if (query.isEnabled) void query.refetch();
                }
          }
          loading={permission.loading || isInitialQueryPending(query)}
          saving={save.isPending || submit.isPending}
          saveBlocked={attachments.uploading}
          dirtyRevision={revision}
          transformValues={attachments.withValues}
          onSave={async (values) => {
            await save.mutateAsync(values);
          }}
          onSubmit={
            expense
              ? undefined
              : async (values) => {
                  await submit.mutateAsync(values);
                }
          }
          onExit={exit}
          closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
          headerActions={
            expense
              ? [{ builtin: 'save' }, { builtin: 'exit' }]
              : [
                  { builtin: 'save' },
                  { builtin: 'submit' },
                  ...(result
                    ? [
                        {
                          key: 'expense',
                          label: '查看报销单 ' + result.number,
                          onClick: () =>
                            useWorkbenchStore
                              .getState()
                              .openBillTab(
                                props.appNumber,
                                componentKeys.expenseEdit,
                                result.id,
                                targetAccess.can(expenseAccess.permissions.save)
                                  ? OperationType.EDIT
                                  : OperationType.VIEW,
                              ),
                        },
                      ]
                    : []),
                  ...history.actions,
                  { builtin: 'exit' },
                ]
          }
          sections={[
            ...sections,
            ...(expense
              ? [
                  {
                    key: 'attachments',
                    label: '票据附件',
                    content: (editable: boolean) => (
                      <BusinessAttachmentPanel
                        resourceType="demo.office.expense"
                        attachments={attachments.attachments}
                        editable={editable}
                        onChange={attachments.update}
                        onUploadingChange={attachments.setUploading}
                      />
                    ),
                  },
                ]
              : []),
          ]}
        />
      </div>
      {history.view}
      {history.dialog}
    </>
  );
}
