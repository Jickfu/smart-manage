import BillActionReport from './BillActionReport';
import { useBillDraw } from '../billConversion/runtime/useBillDraw';
import { inspectRules } from './businessRules';
import { useCallback, useMemo, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { Spin, type FormInstance } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import type { PageAction } from '@/domain/common/page/command/pageActions';
import EditPage from '@/domain/common/page/edit/EditPage';
import { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { generateUUID } from '@/utils';
import { useBillConversion } from '../billConversion/runtime/useBillConversion';
import { invalidateRelatedBills } from '../billConversion/runtime/queryKeys';
import { billApi, type BillCommand } from './api';
import { billSections, billAttachmentSections } from './billSections';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import {
  billEditorDefinition,
  fieldAccessKey,
  buildBillCommand,
  initialBillValues,
  missingSubmitField,
} from './billValues';
import { BillEventContext } from './billEventContext';
import { useBillCommands } from './useBillCommands';
import { commandLabel } from './commandButtons';
import { usePrintAction } from '../billPrint/usePrintAction';
import { editCommands } from './commandModel';
import { useBillFormHandlers } from './useBillFormHandlers';
import { billQueryKeys, masterDataRefreshKeys } from './queryKeys';
import { allowsRowAction } from './rowActions';
import { useMasterTree } from './masterTree';
import type { PublishedBill } from './types';
import { usePublishedBill } from './usePublishedBill';
import { createReferenceResolver, ReferenceResolutionContext } from './referenceResolution';

export default function BillEditPage(props: PageComponentProps) {
  const query = usePublishedBill(props.componentKey);
  if (!query.data)
    return query.error ? (
      <RequestErrorState error={query.error} onRetry={() => void query.refetch()} />
    ) : (
      <Spin />
    );
  return (
    <BillEditor
      {...props}
      published={query.data}
      accessError={query.error}
      reload={query.refetch}
    />
  );
}

function BillEditor(
  props: PageComponentProps & {
    published: PublishedBill;
    accessError: Error | null;
    reload: () => Promise<unknown>;
  },
) {
  const [today] = useState(() => beijingNow().format(DATE_FORMAT));
  const client = useQueryClient();
  const { published, billId, accessError } = props;
  const objectKey = published.definition.objectKey;
  const latest = { objectKey, publishedVersion: published.publishedVersion };
  const can = (action: string) => !accessError && published.permissions.includes(action);
  const canView = can('listPage') && can('detail');
  const { isAddNew, exit, savedWithoutDetail, afterSave } = useEditSavePostCommit(
    props,
    (id) =>
      published.definition.masterData
        ? masterDataRefreshKeys()
        : [billQueryKeys.lists(objectKey), billQueryKeys.detail(latest, id)],
    canView,
  );
  const detailQuery = useQuery({
    queryKey: billQueryKeys.detail(latest, billId),
    queryFn: () => billApi.detail(latest, billId!),
    meta: { errorPresentation: 'local-initial' },
    enabled: props.active && !isAddNew && Boolean(billId) && canView,
  });
  // 保存和提交权限跟随最新详情，不能沿用首次修改时冻结的业务快照。
  const canSave =
    canView &&
    can('save') &&
    published.definition.operations.includes('save') &&
    (isAddNew || allowsRowAction(detailQuery.data, 'save'));
  const canSubmit =
    canSave &&
    can('submit') &&
    published.definition.operations.includes('submit') &&
    (isAddNew || allowsRowAction(detailQuery.data, 'submit'));
  // 首次修改同时固定定义和业务数据。新版发布后仍可查看旧输入，禁止将其按新字段提交。
  const snapshot = useEditSnapshot({
    published,
    detail: detailQuery.data,
    version: detailQuery.data?.version,
  });
  const source = snapshot.data!;
  const { publishedVersion } = source.published;
  const definition = useMemo(
    () => billEditorDefinition(source.published.definition, source.detail?.lockedFields),
    [source.published.definition, source.detail?.lockedFields],
  );
  const attachments = useEditAttachments(
    definition.attachments
      ? { resourceType: objectKey, initialAttachments: source.detail?.attachments ?? undefined }
      : undefined,
    snapshot.capture,
  );
  const revision = { objectKey, publishedVersion };
  const obsolete = publishedVersion !== latest.publishedVersion;
  const accessChanged =
    snapshot.editing &&
    fieldAccessKey(source.published.definition) !== fieldAccessKey(published.definition);
  const master = definition.masterData;
  const needsParents = master?.structure === 'TREE';
  const tree = useMasterTree(revision, needsParents && props.active && canView && !obsolete);
  const treeNodeId = isAddNew ? props.context?.treeNodeId : undefined;
  const initialValues = useMemo(
    () => initialBillValues(definition, today, source.detail, treeNodeId),
    [definition, today, source.detail, treeNodeId],
  );
  const feedback = useOperationFeedback();
  const [creationRequestId] = useState(generateUUID);
  const submitIntent = useRef({ content: '', requestId: '' });
  const mutation = useCommandMutation({
    mutationFn: ({ command, submit }: { command: BillCommand; submit: boolean }) =>
      submit ? billApi.submit(command) : billApi.save(command),
    onSuccess: (id, { submit }) => {
      formPlugins.notify({ event: 'form.afterOperation', operation: submit ? 'submit' : 'save' });
      if (!master && (!isAddNew || (submit && definition.workflowEnabled)))
        invalidateRelatedBills(client);
      return submit ? afterSave(id, '提交成功', OperationType.VIEW) : afterSave(id);
    },
  });
  const activeForm = useRef<FormInstance | null>(null);
  async function write(values: Record<string, unknown>, submit: boolean, validateOnly = false) {
    const command = buildBillCommand(
      definition,
      { ...revision, expectedOrgId: source.published.orgId },
      values,
      source.detail,
    );
    // 新增行未解析的默认值由后端补齐；已有行必须保留显式字段，避免复制中的引用覆盖历史值。
    for (const entity of definition.entities) {
      const rows = entity.key === 'head' ? [command] : (command.entries[entity.key] ?? []);
      const waiting = entity.fields.find(
        (field) =>
          !field.access &&
          field.rules?.defaultSource === 'REFERENCE' &&
          rows.some((row) => row.id && !Object.hasOwn(row.values, field.key)),
      );
      if (waiting) {
        feedback.warning('请等待“' + waiting.name + '”的引用加载完成，或检查引用是否有效');
        return false;
      }
    }
    const { issue, incomplete } = inspectRules(definition, values, submit);
    if (issue) {
      feedback.warning(issue.message);
      activeForm.current?.setFields([{ name: issue.path, errors: [issue.message] }]);
      activeForm.current?.scrollToField(issue.path, { focus: true });
      return false;
    }
    const missing = submit && missingSubmitField(definition, command);
    if (missing) {
      feedback.warning(missing);
      return false;
    }
    if (validateOnly) {
      if (incomplete) {
        feedback.warning('部分规则需要引用数据或服务端计算，尚未完成校验');
        return false;
      }
      if (!formPlugins.notify({ event: 'form.beforeOperation', operation: 'validate' }))
        return false;
      formPlugins.notify({ event: 'form.afterOperation', operation: 'validate' });
      feedback.success('表单校验通过');
      return true;
    }
    if (isAddNew) {
      // 新单的保存和提交共享创建意图，响应丢失后切换操作也不能再生成一张单据。
      command.requestId = creationRequestId;
    } else if (submit && definition.workflowEnabled) {
      // 审批提交可能在网络超时前已执行自动节点。同一轮、同一内容重试时必须复用请求号。
      const content = JSON.stringify(command);
      if (content !== submitIntent.current.content)
        submitIntent.current = { content, requestId: generateUUID() };
      command.requestId = submitIntent.current.requestId;
    }
    if (
      !formPlugins.notify({ event: 'form.beforeOperation', operation: submit ? 'submit' : 'save' })
    )
      return false;
    await mutation.mutateAsync({ command, submit });
  }
  const denied = isAddNew ? !canSave : !canView || !billId;
  const error =
    accessError ??
    (accessChanged ? createAccessDeniedError('字段权限已变化，请重新打开后再操作') : null) ??
    (denied
      ? createAccessDeniedError('没有访问此对象的权限')
      : getBlockingQueryError(detailQuery)) ??
    (needsParents ? tree.error : null);
  // 提交后原页签保持 VIEW。只有已有审批轮次且退回暂存的单据可以在原页签恢复编辑。
  const hasRound = !!definition.workflowEnabled && !!detailQuery.data?.currentInstanceId;
  const canEditRecord =
    (master ? !!detailQuery.data?.enabled : isStandardBillEditable(detailQuery.data?.billStatus)) &&
    (props.operationType !== OperationType.VIEW || hasRound);
  const editable = canSave && !obsolete && !accessChanged && (isAddNew || canEditRecord);
  const editMode = isAddNew ? OperationType.ADDNEW : OperationType.EDIT;
  const formPlugins = useBillFormHandlers(
    definition,
    editable && !error && (isAddNew || !!source.detail),
    source.detail,
  );
  const { init } = formPlugins;
  const onFormReady = useCallback(
    (form: FormInstance) => {
      activeForm.current = form;
      const dispose = init(form);
      return () => {
        activeForm.current = null;
        dispose?.();
      };
    },
    [init],
  );
  const resolve = useMemo(
    () => createReferenceResolver({ objectKey, publishedVersion }),
    [objectKey, publishedVersion],
  );
  const canRead = !master && canView && !isAddNew && !!source.detail && !error && !obsolete;
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: objectKey,
    active: props.active,
    canRead,
    record: detailQuery.data,
    loadHistory: (id) => billApi.workflowRounds(objectKey, id),
    onReturn: () => {
      if (detailQuery.isEnabled) void detailQuery.refetch();
    },
  });
  const append = useBillDraw({
    objectKey,
    active: props.active,
    canCreate:
      !!source.detail &&
      editable &&
      canRead &&
      source.detail.billStatus === 'A' &&
      !!source.detail.entries &&
      Object.keys(source.detail.entries).length > 0,
    appendTo: source.detail,
    disabled:
      snapshot.editing || attachments.uploading || !!formPlugins.notice || detailQuery.isFetching,
  });
  const printing = usePrintAction(
    {
      key: objectKey,
      version: publishedVersion,
      purpose: 'BILL',
      ids: source.detail ? [source.detail.id] : [],
    },
    props.active && canRead && can('print') && !!source.detail,
    obsolete || detailQuery.isFetching,
  );
  const conversion = useBillConversion({
    objectKey,
    record: source.detail,
    active: props.active,
    canRead,
    pushBlocked:
      snapshot.editing ||
      attachments.uploading ||
      !!formPlugins.notice ||
      detailQuery.isFetching ||
      !allowsRowAction(detailQuery.data, 'push'),
  });
  const commands = useBillCommands(
    published,
    !editable ||
      !canRead ||
      snapshot.editing ||
      attachments.uploading ||
      !!formPlugins.notice ||
      detailQuery.isFetching ||
      mutation.isPending,
    (event, operation) => formPlugins.notify({ event: 'form.' + event, operation }),
  );
  const buttons = editCommands(definition);
  const save = buttons.find((item) => item.operation === 'save')?.command;
  const submit = buttons.find((item) => item.operation === 'submit')?.command;
  const validate = buttons.find((item) => item.operation === 'validate')?.command;
  if (savedWithoutDetail) return null;
  return (
    <>
      <div className="sm-bill-origin" hidden={Boolean(history.view)}>
        <BillEventContext.Provider value={formPlugins.notify}>
          <ReferenceResolutionContext.Provider
            value={{
              resolve,
              apply: formPlugins.applyReferenceDefaults,
              previous: !master && !error && !obsolete && canView ? detailQuery.data : undefined,
            }}
          >
            <EditPage
              title={definition.name}
              initialValues={initialValues}
              snapshot={snapshot}
              closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
              operationType={editable ? editMode : OperationType.VIEW}
              editable={editable}
              beforeCommand={(operation) =>
                formPlugins.notify({ event: 'form.buttonClick', operation })
              }
              saveLabel={commandLabel(save)}
              submitLabel={commandLabel(submit)}
              validation={
                validate
                  ? {
                      label: commandLabel(validate),
                      onValidated: (values) =>
                        write(values, definition.operations.includes('submit'), true),
                    }
                  : undefined
              }
              headerActions={buttons.flatMap(
                (item): PageAction<'save' | 'submit' | 'validate' | 'exit'>[] => {
                  // 联查和审批历史只在运行时提供，保持在业务按钮之后、退出之前。
                  if (item.operation === 'exit')
                    return [
                      ...append.actions,
                      ...conversion.actions,
                      ...printing.actions,
                      ...(history.available ? history.actions : []),
                      { builtin: 'exit' },
                    ];
                  if (item.operation !== 'custom') return [{ builtin: item.operation }];
                  const action =
                    canRead && editable ? commands.action(item.command, source.detail) : undefined;
                  return action ? [action] : [];
                },
              )}
              dirtyRevision={attachments.dirtyRevision}
              transformValues={attachments.withValues}
              sections={[
                ...billSections(
                  definition,
                  source.detail?.billStatus,
                  revision,
                  undefined,
                  undefined,
                  // 资料表头的启停状态与编辑权限同步刷新，业务输入和提交版本仍取编辑快照。
                  { record: obsolete ? source.detail : detailQuery.data, nodes: tree.data?.nodes },
                ),
                ...billAttachmentSections(definition, {
                  record: source.detail,
                  editor: attachments,
                }),
              ]}
              notice={
                obsolete
                  ? {
                      key: 'definition-changed',
                      type: 'warning',
                      title:
                        (master ? '资料' : '单据') + '定义已有新版本，请保留当前输入后重新打开。',
                    }
                  : formPlugins.notice
              }
              saveBlocked={Boolean(formPlugins.notice) || attachments.uploading}
              loading={
                (!isAddNew && isInitialQueryPending(detailQuery)) || (needsParents && tree.loading)
              }
              error={error}
              onRetry={() => {
                if (accessError || accessChanged || denied) void props.reload();
                else if (needsParents && tree.error) tree.reload();
                else if (detailQuery.isEnabled) void detailQuery.refetch();
              }}
              onFormReady={onFormReady}
              onValuesChange={(changed, _all, form) => formPlugins.change(changed, form)}
              onSave={editable ? (values) => write(values, false) : undefined}
              onSubmit={editable && canSubmit ? (values) => write(values, true) : undefined}
              saving={mutation.isPending || commands.pending}
              onExit={exit}
            />
            {printing.dialog}
            {append.dialog}
            {conversion.dialog}
          </ReferenceResolutionContext.Provider>
        </BillEventContext.Provider>
      </div>
      {history.view}
      {history.dialog}
      {commands.report && <BillActionReport {...commands.report} />}
    </>
  );
}
