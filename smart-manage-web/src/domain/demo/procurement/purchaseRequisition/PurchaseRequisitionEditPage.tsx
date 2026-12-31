import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { ApiError } from '@/api/ApiError';
import { useUserStore } from '@/stores/user';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useMemo, useRef, useState } from 'react';
import type { Key } from 'react';
import { Form, Input, InputNumber } from 'antd';
import { BeijingDatePicker as DatePicker } from '@/domain/common/component/BeijingDatePicker';
import type { ColumnsType } from 'antd/es/table';
import type { FormListFieldData, FormListOperation } from 'antd/es/form';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEditSnapshot } from '@/domain/common/page/edit/useEditSnapshot';
import EditPage from '@/domain/common/page/edit/EditPage';
import type { EditField } from '@/domain/common/page/edit/EditPage';
import { EditFormFields } from '@/domain/common/page/edit/EditFormFields';
import { BusinessAttachmentPanel } from '@/domain/common/attachment/BusinessAttachmentPanel';
import { useEditAttachments } from '@/domain/common/page/edit/useEditAttachments';
import {
  getDatePickerValueProps,
  normalizeDatePickerValue,
} from '@/domain/common/page/edit/dateFormValue';
import { OperationType } from '@/domain/common/page/types';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useCommandMutation } from '@/domain/common/page/command/useCommandMutation';
import { EditSectionActionButton } from '@/domain/common/page/edit/EditSectionActionButton';
import { useEditSavePostCommit } from '@/domain/common/page/edit/useEditSavePostCommit';
import {
  EditableDetailTable,
  RequiredDetailColumnTitle,
} from '@/domain/common/component/EditableDetailTable';
import { useBillConversion } from '@/domain/sys/development/billConversion/runtime/useBillConversion';
import { invalidateRelatedBills } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { purchaseRequisitionApi } from './api';
import { purchaseRequisitionAccess } from './permissions';
import { purchaseRequisitionQueryKeys } from './queryKeys';
import type {
  PurchaseRequisitionCreateNewDataVO,
  PurchaseRequisitionDetailVO,
  PurchaseRequisitionEntry,
  PurchaseRequisitionSaveForm,
} from './types';
import './PurchaseRequisitionEditPage.css';

const OBJECT_KEY = 'demo.procurement.purchase-requisition';

const buildFields = (status?: string): EditField[] => [
  {
    label: '编码',
    dataIndex: 'number',
    type: 'text',
    disabled: true,
    placeholder: '保存时自动生成',
  },
  {
    label: '主题',
    dataIndex: 'subject',
    type: 'text',
    rules: [
      { required: true, whitespace: true, message: '主题不能为空' },
      { max: 255, message: '主题不能超过255个字符' },
    ],
  },
  {
    label: '业务日期',
    dataIndex: 'bizDate',
    type: 'date',
    disabled: true,
    placeholder: 'YYYY-MM-DD',
    rules: [{ required: true, message: '业务日期不能为空' }],
  },
  { label: '需求日期', dataIndex: 'requiredDate', type: 'date', placeholder: 'YYYY-MM-DD' },
  ...(status
    ? [
        {
          label: '单据状态',
          dataIndex: 'billStatusName',
          type: 'custom' as const,
          content: status,
        },
      ]
    : []),
  {
    label: '申请原因',
    dataIndex: 'reason',
    type: 'textarea',
    fullWidth: true,
    rules: [{ max: 1000, message: '申请原因不能超过1000个字符' }],
  },
];

function isDetail(
  source: PurchaseRequisitionDetailVO | PurchaseRequisitionCreateNewDataVO,
): source is PurchaseRequisitionDetailVO {
  return 'id' in source;
}

const PurchaseRequisitionEditPage = (props: PageComponentProps) => {
  const queryClient = useQueryClient();
  const [entrySelection, setEntrySelection] = useState<{
    billId?: string;
    version?: number;
    keys: Key[];
    index?: number;
    count: number;
  }>();
  const entryOperationsRef = useRef<FormListOperation | null>(null);
  const entryIndexByKeyRef = useRef(new Map<Key, number>());
  const { appNumber, tabKey, billId, operationType } = props;
  const access = usePermissionAccess(purchaseRequisitionAccess.prefix);
  const canView = access.can(purchaseRequisitionAccess.permissions.detail);
  const canSave = access.can(purchaseRequisitionAccess.permissions.save);
  const { isAddNew, afterSave, exit, savedWithoutDetail } = useEditSavePostCommit(
    props,
    (id) => [
      purchaseRequisitionQueryKeys.lists(),
      purchaseRequisitionQueryKeys.detail(id),
      purchaseRequisitionQueryKeys.summary(),
    ],
    canView,
  );
  const sourceQuery = useQuery<PurchaseRequisitionDetailVO | PurchaseRequisitionCreateNewDataVO>({
    meta: { errorPresentation: 'local-initial' },
    queryKey: isAddNew
      ? purchaseRequisitionQueryKeys.createNewData(tabKey)
      : purchaseRequisitionQueryKeys.detail(billId),
    queryFn: () =>
      isAddNew ? purchaseRequisitionApi.createNewData() : purchaseRequisitionApi.detail(billId!),
    enabled: isAddNew ? canSave : canView && Boolean(billId),
    // 新增数据按临时页签隔离，其他单据刷新缓存时不能替换本页创建时的组织和草稿。
    staleTime: isAddNew ? 'static' : 0,
  });
  const snapshot = useEditSnapshot(sourceQuery.data);
  const source = snapshot.data;
  const windowOrgId = useUserStore((state) => state.userInfo?.currentOrgId);
  // 其他窗口可能早于本页新增切换组织，不能在仍显示旧组织的窗口里创建新组织的单据。
  const orgMismatch = isAddNew && source && source.orgId !== windowOrgId;
  const detail = source && isDetail(source) ? source : undefined;
  // Form.List 的行键只在同一版明细中有效。仅勾选时可刷新详情，已编辑时跟随冻结的版本。
  const selectedEntry =
    entrySelection?.billId === billId && entrySelection?.version === detail?.version
      ? entrySelection
      : undefined;
  const selectedEntryKeys = selectedEntry?.keys ?? [];
  // 单据已在其他页签提交时保留本地草稿供核对，状态和可编辑性跟随实时详情。
  const status =
    sourceQuery.data && isDetail(sourceQuery.data) ? sourceQuery.data.billStatus : undefined;
  const displayedFields = useMemo(
    () => buildFields(status ? standardBillStatusCatalog.require(status).label : undefined),
    [status],
  );
  const attachmentController = useEditAttachments(
    {
      resourceType: OBJECT_KEY,
      initialAttachments: source?.attachments,
    },
    snapshot.capture,
  );
  const initialValues = useMemo(
    () =>
      source
        ? {
            number: detail?.number ?? '',
            subject: detail?.subject ?? '',
            bizDate: source.bizDate,
            requiredDate: detail?.requiredDate ?? '',
            reason: detail?.reason ?? '',
            entries: source.entries ?? [],
          }
        : {},
    [detail, source],
  );

  const persist = async (values: Record<string, unknown>, submit: boolean) => {
    const entries = values.entries as PurchaseRequisitionEntry[];
    const retained = new Set(entries.map((entry) => entry.id));
    const form: PurchaseRequisitionSaveForm = {
      id: billId,
      version: detail?.version,
      expectedOrgId: isAddNew ? source?.orgId : undefined,
      subject: String(values.subject).trim(),
      bizDate: String(values.bizDate),
      requiredDate: values.requiredDate ? String(values.requiredDate) : undefined,
      reason: values.reason ? String(values.reason) : undefined,
      attachmentIds: values.attachmentIds as string[] | undefined,
      attachmentUploadSessions: values.attachmentUploadSessions as
        | Record<string, string>
        | undefined,
      removedEntryIds: detail?.entries.flatMap(({ id }) => (id && !retained.has(id) ? [id] : [])),
      entries: entries.map((entry, index) => ({
        ...entry,
        materialName: entry.materialName.trim(),
        unit: entry.unit.trim(),
        sort: index + 1,
      })),
    };
    // 提交接口接收完整聚合，在一个后端事务中完成保存和状态推进。
    return submit ? purchaseRequisitionApi.submit(form) : purchaseRequisitionApi.save(form);
  };

  const saveMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, false),
    onSuccess: (savedId) => {
      if (!isAddNew) invalidateRelatedBills(queryClient);
      return afterSave(savedId);
    },
  });
  const submitMutation = useCommandMutation({
    mutationFn: (values: Record<string, unknown>) => persist(values, true),
    onSuccess: (savedId) => {
      if (!isAddNew) invalidateRelatedBills(queryClient);
      return afterSave(savedId, '提交成功', OperationType.VIEW);
    },
  });

  const conversion = useBillConversion({
    objectKey: OBJECT_KEY,
    record: detail,
    active: props.active,
    canRead:
      !!detail &&
      detail.orgId === windowOrgId &&
      canView &&
      access.can(purchaseRequisitionAccess.permissions.list) &&
      !getBlockingQueryError(sourceQuery),
    pushBlocked: snapshot.editing || attachmentController.uploading || sourceQuery.isFetching,
  });

  const renderEntries = (editable: boolean) => (
    <Form.List
      name="entries"
      rules={[
        {
          validator: async (_rule, entries: PurchaseRequisitionEntry[] | undefined) => {
            if (!entries?.length) throw new Error('至少需要一条明细');
          },
        },
      ]}
    >
      {(entryFields, { add, remove, move }) => {
        entryOperationsRef.current = { add, remove, move };
        entryIndexByKeyRef.current = new Map(entryFields.map((field) => [field.key, field.name]));
        // 提交校验时选择列会随编辑状态切换，业务列使用固定键避免表单项复用相邻列的校验规则。
        const columns: ColumnsType<FormListFieldData> = [
          {
            title: <RequiredDetailColumnTitle>物料名称</RequiredDetailColumnTitle>,
            dataIndex: 'materialName',
            width: 200,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'materialName']}
                rules={[
                  { required: true, whitespace: true, message: '请输入物料名称' },
                  { max: 255, message: `第 ${field.name + 1} 行物料名称不能超过255个字符` },
                ]}
              >
                <Input variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: '规格型号',
            key: 'specification',
            width: 160,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'specification']}
                rules={[{ max: 255, message: `第 ${field.name + 1} 行规格型号不能超过255个字符` }]}
              >
                <Input variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: <RequiredDetailColumnTitle>单位</RequiredDetailColumnTitle>,
            key: 'unit',
            width: 100,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'unit']}
                rules={[
                  { required: true, whitespace: true, message: '请输入单位' },
                  { max: 32, message: `第 ${field.name + 1} 行单位不能超过32个字符` },
                ]}
              >
                <Input variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: <RequiredDetailColumnTitle>数量</RequiredDetailColumnTitle>,
            key: 'quantity',
            // 六位小数的长数量须在编辑态和查看态完整显示，窄区域沿用表格横向滚动。
            width: 180,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'quantity']}
                rules={[
                  { required: true, message: '请输入数量' },
                  // InputNumber 的 min 和 precision 会在失焦时改写越界输入，改由表单拒绝。
                  {
                    pattern: /^(?!0+(?:\.0+)?$)\d{1,13}(?:\.\d{1,6})?$/,
                    message: '数量须大于 0，最多 13 位整数和 6 位小数',
                  },
                ]}
              >
                <InputNumber variant="borderless" stringMode disabled={!editable} />
              </Form.Item>
            ),
          },
          {
            title: '需求日期',
            key: 'requiredDate',
            width: 140,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'requiredDate']}
                getValueProps={getDatePickerValueProps}
                normalize={normalizeDatePickerValue}
              >
                <DatePicker
                  className="sm-purchase-entry-date-picker"
                  placeholder="YYYY-MM-DD"
                  variant="borderless"
                  disabled={!editable}
                />
              </Form.Item>
            ),
          },
          {
            title: '备注',
            key: 'remark',
            width: 180,
            render: (_value, field) => (
              <Form.Item
                name={[field.name, 'remark']}
                rules={[{ max: 500, message: `第 ${field.name + 1} 行备注不能超过500个字符` }]}
              >
                <Input variant="borderless" disabled={!editable} />
              </Form.Item>
            ),
          },
        ];
        return (
          <div className="sm-purchase-requisition-entries">
            {/* 表单校验只返回已注册的字段。明细重排时持久 ID 必须跟随行移动。 */}
            {entryFields.map((field) => (
              <Form.Item key={field.key} name={[field.name, 'id']} hidden>
                <Input />
              </Form.Item>
            ))}
            <EditableDetailTable
              editable={editable}
              rowKey={(field) => field.key}
              columns={columns}
              dataSource={entryFields}
              selectedRowKeys={selectedEntryKeys}
              onSelectedRowKeysChange={(keys) => {
                setEntrySelection({
                  billId,
                  version: detail?.version,
                  keys,
                  index:
                    keys.length === 1
                      ? entryFields.find((field) => field.key === keys[0])?.name
                      : undefined,
                  count: entryFields.length,
                });
              }}
            />
          </div>
        );
      }}
    </Form.List>
  );

  const moveEntry = (offset: number) => {
    if (selectedEntry?.index === undefined) return;
    const next = selectedEntry.index + offset;
    entryOperationsRef.current?.move(selectedEntry.index, next);
    setEntrySelection({ ...selectedEntry, index: next });
  };

  const renderEntryActions = (editable: boolean) =>
    editable ? (
      <div className="sm-purchase-entry-actions">
        <EditSectionActionButton
          onClick={() => {
            entryOperationsRef.current?.add({ quantity: '1' });
            setEntrySelection(undefined);
          }}
        >
          新增
        </EditSectionActionButton>
        <EditSectionActionButton
          disabled={selectedEntry?.index === undefined || selectedEntry.index === 0}
          onClick={() => moveEntry(-1)}
        >
          上移
        </EditSectionActionButton>
        <EditSectionActionButton
          disabled={
            selectedEntry?.index === undefined || selectedEntry.index + 1 === selectedEntry.count
          }
          onClick={() => moveEntry(1)}
        >
          下移
        </EditSectionActionButton>
        <EditSectionActionButton
          danger
          disabled={selectedEntryKeys.length === 0}
          onClick={() => {
            const selectedIndexes = selectedEntryKeys
              .map((key) => entryIndexByKeyRef.current.get(key))
              .filter((index): index is number => index !== undefined);
            entryOperationsRef.current?.remove(selectedIndexes);
            setEntrySelection(undefined);
          }}
        >
          删除
        </EditSectionActionButton>
      </div>
    ) : undefined;

  if (savedWithoutDetail) return null;
  const denied = !access.loading && !(isAddNew ? canSave : canView);
  const accessError =
    access.error ?? (denied ? createAccessDeniedError('没有访问此采购申请的权限') : null);

  return (
    <>
      <EditPage
        headerActions={[
          { builtin: 'save' },
          { builtin: 'submit' },
          ...conversion.actions,
          { builtin: 'exit' },
        ]}
        snapshot={snapshot}
        access={purchaseRequisitionAccess}
        title="采购申请"
        sections={[
          {
            key: 'basic',
            label: '基本信息',
            content: (editable) => <EditFormFields fields={displayedFields} editable={editable} />,
          },
          {
            key: 'entries',
            label: '明细信息',
            content: renderEntries,
            extra: renderEntryActions,
          },
          {
            key: 'attachments',
            label: '附件',
            content: (editable) => (
              <BusinessAttachmentPanel
                resourceType={OBJECT_KEY}
                attachments={attachmentController.attachments}
                onUploadingChange={attachmentController.setUploading}
                editable={editable && canSave}
                onChange={attachmentController.update}
              />
            ),
          },
        ]}
        initialValues={initialValues}
        editable={isAddNew || isStandardBillEditable(status)}
        operationType={operationType ?? OperationType.EDIT}
        closeGuard={{ appNumber, tabKey }}
        dirtyRevision={attachmentController.dirtyRevision}
        saveBlocked={attachmentController.uploading}
        transformValues={attachmentController.withValues}
        loading={access.loading || isInitialQueryPending(sourceQuery)}
        error={
          accessError ??
          (orgMismatch
            ? new ApiError({
                source: 'API',
                feedbackLevel: 'WARNING',
                message: '当前组织已变化，请刷新窗口，或在其他窗口切回原组织后重试',
              })
            : getBlockingQueryError(sourceQuery))
        }
        onRetry={() => (accessError ? access.refetch() : sourceQuery.refetch())}
        onSave={async (values) => {
          await saveMutation.mutateAsync(values);
        }}
        onSubmit={async (values) => {
          await submitMutation.mutateAsync(values);
        }}
        saving={saveMutation.isPending || submitMutation.isPending}
        onExit={exit}
      />
      {conversion.dialog}
    </>
  );
};

export default PurchaseRequisitionEditPage;
