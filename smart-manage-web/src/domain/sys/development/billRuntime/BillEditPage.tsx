import { useMemo, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Spin } from 'antd';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { isStandardBillEditable } from '@/domain/common/bill/billStatus';
import { beijingNow, DATE_FORMAT } from '@/domain/common/component/beijingTime';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import EditPage from '@/domain/common/page/edit/EditPage';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import { OperationType, type PageComponentProps } from '@/domain/common/page/types';
import { billApi, type BillCommand } from './api';
import { billSections } from './billSections';
import { useOperationFeedback } from '@/domain/common/component/useOperationFeedback';
import { buildBillCommand, initialBillValues, missingSubmitField } from './billValues';
import { useBillFormHandlers } from './useBillFormHandlers';
import { billQueryKeys } from './queryKeys';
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
  const { published, billId, accessError } = props;
  const objectKey = published.definition.objectKey;
  const latest = { objectKey, publishedVersion: published.publishedVersion };
  const can = (action: string) => !accessError && published.permissions.includes(action);
  const canView = can('listPage') && can('detail');
  const canSave = canView && can('save') && published.definition.operations.includes('save');
  const canSubmit = canSave && can('submit') && published.definition.operations.includes('submit');
  const { isAddNew, exit, savedWithoutDetail, afterSave } = useEditSavePostCommit(
    props,
    (id) => [billQueryKeys.lists(objectKey), billQueryKeys.detail(latest, id)],
    canView,
  );
  const detailQuery = useQuery({
    queryKey: billQueryKeys.detail(latest, billId),
    queryFn: () => billApi.detail(latest, billId!),
    meta: { errorPresentation: 'local-initial' },
    enabled: !isAddNew && Boolean(billId) && canView,
  });
  // 首次修改同时固定定义和业务数据。新版发布后仍可查看旧输入，禁止将其按新字段提交。
  const snapshot = useEditSnapshot({
    published,
    detail: detailQuery.data,
    version: detailQuery.data?.version,
  });
  const source = snapshot.data!;
  const { definition, publishedVersion } = source.published;
  const revision = { objectKey, publishedVersion };
  const obsolete = publishedVersion !== latest.publishedVersion;
  const initialValues = useMemo(
    () => initialBillValues(definition, today, source.detail),
    [definition, today, source.detail],
  );
  const feedback = useOperationFeedback();
  const mutation = useCommandMutation({
    mutationFn: ({ command, submit }: { command: BillCommand; submit: boolean }) =>
      submit ? billApi.submit(command) : billApi.save(command),
    onSuccess: (id, { submit }) =>
      submit ? afterSave(id, '提交成功', OperationType.VIEW) : afterSave(id),
  });
  async function write(values: Record<string, unknown>, submit: boolean) {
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
          field.rules?.defaultSource === 'REFERENCE' &&
          rows.some((row) => row.id && !Object.hasOwn(row.values, field.key)),
      );
      if (waiting) {
        feedback.warning('请等待“' + waiting.name + '”的引用加载完成，或检查引用是否有效');
        return false;
      }
    }
    const missing = submit && missingSubmitField(definition, command);
    if (missing) {
      feedback.warning(missing);
      return false;
    }
    await mutation.mutateAsync({ command, submit });
  }
  const denied = isAddNew ? !canSave : !canView || !billId;
  const error =
    accessError ??
    (denied ? createAccessDeniedError('没有访问此单据的权限') : getBlockingQueryError(detailQuery));
  const editable =
    canSave && (isAddNew || isStandardBillEditable(detailQuery.data?.billStatus)) && !obsolete;
  const formPlugins = useBillFormHandlers(
    definition,
    editable &&
      !error &&
      props.operationType !== OperationType.VIEW &&
      (isAddNew || !!source.detail),
    source.detail,
  );
  const resolve = useMemo(
    () => createReferenceResolver({ objectKey, publishedVersion }),
    [objectKey, publishedVersion],
  );
  if (savedWithoutDetail) return null;
  return (
    <ReferenceResolutionContext.Provider
      value={{ resolve, apply: formPlugins.applyReferenceDefaults }}
    >
      <EditPage
        title={definition.name}
        initialValues={initialValues}
        snapshot={snapshot}
        closeGuard={{ appNumber: props.appNumber, tabKey: props.tabKey }}
        operationType={editable ? (props.operationType ?? OperationType.EDIT) : OperationType.VIEW}
        editable={editable}
        sections={billSections(definition, source.detail?.billStatus, revision)}
        notice={
          obsolete
            ? {
                key: 'definition-changed',
                type: 'warning',
                title: '单据定义已有新版本，请保留当前输入后重新打开。',
              }
            : formPlugins.notice
        }
        saveBlocked={Boolean(formPlugins.notice)}
        loading={!isAddNew && isInitialQueryPending(detailQuery)}
        error={error}
        onRetry={() => void (accessError || denied ? props.reload() : detailQuery.refetch())}
        onFormReady={formPlugins.init}
        onValuesChange={(changed, _all, form) => formPlugins.change(changed, form)}
        onSave={canSave ? (values) => write(values, false) : undefined}
        onSubmit={canSubmit ? (values) => write(values, true) : undefined}
        saving={mutation.isPending}
        onExit={exit}
      />
    </ReferenceResolutionContext.Provider>
  );
}
