import { useState } from 'react';
import BillImportDialog from '@/domain/sys/development/billExchange/BillImportDialog';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { createAccessDeniedError } from '@/domain/common/page/access/access';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Button, Tag } from 'antd';
import { useUserStore } from '@/stores/user';
import { useQueryClient } from '@tanstack/react-query';
import type { ColumnsType } from 'antd/es/table';
import ListPage from '@/domain/common/page/list/ListPage';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { componentKeys } from '@/domain/demo/componentKeys';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { OperationType } from '@/domain/common/page/types';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { useBillConversion } from '@/domain/sys/development/billConversion/runtime/useBillConversion';
import { useBillDraw } from '@/domain/sys/development/billConversion/runtime/useBillDraw';
import { invalidateRelatedBills } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { purchaseRequisitionApi } from './api';
import { purchaseRequisitionAccess } from './permissions';
import { purchaseRequisitionQueryKeys } from './queryKeys';
import type { PurchaseRequisitionListVO } from './types';
import type { ListColumnFeatures } from '@/domain/common/page/list/listQuery';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { serializeListFilters } from '@/domain/common/page/list/listQuery';
import { useArtifactExport } from '@/domain/common/dataExchange/useArtifactExport';
import { EXPORT_LIMIT, getExportLimitNotice } from '@/domain/common/dataExchange/exportLimit';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { DataExchangeActions } from '@/domain/common/dataExchange/DataExchangeActions';

const EDIT_COMPONENT_KEY = componentKeys.purchaseRequisitionEdit;
const purchaseRevision = {
  objectKey: 'demo.procurement.purchase-requisition',
  publishedVersion: 1,
};

const columnFeatures: ListColumnFeatures = {
  number: { label: '编码', filter: { type: 'string' }, sorter: true },
  subject: { label: '主题', filter: { type: 'string' } },
  bizDate: { label: '业务日期', filter: { type: 'date' }, sorter: true },
  requiredDate: { label: '需求日期', filter: { type: 'date' }, sorter: true },
  billStatus: {
    label: '单据状态',
    filter: {
      type: 'enum',
      options: [...standardBillStatusCatalog.options],
    },
  },
  createTime: { label: '创建时间', filter: { type: 'date' }, sorter: true },
};

const PurchaseRequisitionListPage = (props: PageComponentProps) => {
  const confirmOperation = useOperationConfirm();
  const queryClient = useQueryClient();
  const openBillTab = useWorkbenchStore((state) => state.openBillTab);
  const openAddNewTab = useWorkbenchStore((state) => state.openAddNewTab);
  const access = usePermissionAccess(purchaseRequisitionAccess.prefix);
  const canList = access.can(purchaseRequisitionAccess.permissions.list);
  const canView = access.can(purchaseRequisitionAccess.permissions.detail);
  const accessError =
    access.error ??
    (!access.loading && !canList ? createAccessDeniedError('没有查看采购申请列表的权限') : null);
  const listQuery = useListPageQuery({
    enabled: canList,
    queryKey: purchaseRequisitionQueryKeys.list({}),
    queryFn: purchaseRequisitionApi.listPage,
  });
  const {
    selectedRowKeys,
    setSelectedRowKeys,
    selectedRecords,
    singleSelectedRecord,
    clearSelection,
    retainFailed,
  } = useListSelection(listQuery.records, listQuery.selectionScope);
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const [importOrg, setImportOrg] = useState<string>();
  const canCreate = canList && canView && access.can(purchaseRequisitionAccess.permissions.save);
  const canImport = canCreate && access.can(purchaseRequisitionAccess.permissions.import);
  const draw = useBillDraw({
    objectKey: purchaseRevision.objectKey,
    active: props.active,
    canCreate: canCreate && !getBlockingQueryError(listQuery.query),
  });
  const conversion = useBillConversion({
    objectKey: purchaseRevision.objectKey,
    record: singleSelectedRecord?.orgId === orgId ? singleSelectedRecord : undefined,
    records: selectedRecords.every((row) => row.orgId === orgId) ? [...selectedRecords] : undefined,
    active: props.active,
    canRead: canList && canView && !getBlockingQueryError(listQuery.query),
    pushBlocked: listQuery.query.isFetching,
    onPushed: clearSelection,
  });
  const deleteMutation = useIndividualDeleteMutation(
    (record: PurchaseRequisitionListVO) =>
      purchaseRequisitionApi.delete({ id: record.id, version: record.version }),
    retainFailed,
    purchaseRequisitionQueryKeys.detail,
    async () => {
      invalidateRelatedBills(queryClient);
      await Promise.all(
        [purchaseRequisitionQueryKeys.lists(), purchaseRequisitionQueryKeys.summary()].map(
          (queryKey) => queryClient.invalidateQueries({ queryKey }, { throwOnError: true }),
        ),
      );
    },
  );
  const exportNotice = access.can(purchaseRequisitionAccess.permissions.export)
    ? getExportLimitNotice(selectedRowKeys.length, listQuery.total)
    : undefined;
  const exportMutation = useArtifactExport(purchaseRequisitionApi.export, '采购申请导出完成');

  const openDetail = (record: PurchaseRequisitionListVO) => {
    const operationType = isStandardBillEditable(record.billStatus)
      ? OperationType.EDIT
      : OperationType.VIEW;
    openBillTab(props.appNumber, EDIT_COMPONENT_KEY, record.id, operationType);
  };

  const columns: ColumnsType<PurchaseRequisitionListVO> = [
    {
      ellipsis: true,
      title: '编码',
      dataIndex: 'number',
      width: 180,
      render: (value, record) =>
        canView ? (
          <Button type="link" size="small" onClick={() => openDetail(record)}>
            {value}
          </Button>
        ) : (
          value
        ),
    },
    { ellipsis: true, title: '主题', dataIndex: 'subject' },
    { ellipsis: true, title: '业务日期', dataIndex: 'bizDate', width: 120 },
    { ellipsis: true, title: '需求日期', dataIndex: 'requiredDate', width: 120 },
    {
      ellipsis: true,
      title: '单据状态',
      dataIndex: 'billStatus',
      width: 100,
      render: (value: string) => {
        const view = standardBillStatusCatalog.get(value);
        return view ? <Tag color={view.color}>{view.label}</Tag> : value;
      },
    },
    { ellipsis: true, title: '创建时间', dataIndex: 'createTime', width: 180 },
  ];

  const confirmDelete = () => {
    if (selectedRecords.length === 0) return;
    void confirmOperation({
      type: 'delete',
      title: '删除采购申请',
      description: `${formatOperationTargets(selectedRecords.map((record) => record.number))}\n只有暂存状态的采购申请可以删除，是否继续？`,
      confirmText: '删除',
      onConfirm: () => deleteMutation.mutateAsync(selectedRecords),
    });
  };

  return (
    <>
      <ListPage<PurchaseRequisitionListVO>
        {...props}
        toolbarActions={[
          { builtin: 'add' },
          ...draw.actions,
          ...conversion.actions,
          { builtin: 'refresh' },
          { builtin: 'delete' },
        ]}
        title="采购申请"
        access={purchaseRequisitionAccess}
        loading={access.loading || listQuery.query.isLoading}
        error={accessError ?? (getBlockingQueryError(listQuery.query) as Error | null)}
        onRetry={() => (accessError ? access.refetch() : listQuery.query.refetch())}
        tableNotice={exportNotice}
        total={listQuery.total}
        pageNum={listQuery.pageNum}
        pageSize={listQuery.pageSize}
        quickSearchPlaceholder="搜索编码/主题"
        filterSummary={listQuery.keyword ? `关键字：${listQuery.keyword}` : undefined}
        onAddNew={() => openAddNewTab(props.appNumber, EDIT_COMPONENT_KEY)}
        onDelete={confirmDelete}
        onRefresh={listQuery.onRefresh}
        onQuickSearch={listQuery.onSearch}
        onPageChange={listQuery.onPageChange}
        rowKey="id"
        columns={columns}
        expandedFilterFields={['bizDate', 'billStatus']}
        columnFeatures={columnFeatures}
        {...listQuery.columnQueryProps}
        dataSource={canList ? listQuery.records : []}
        selectMode="checkbox"
        selectedRowKeys={selectedRowKeys}
        onSelectChange={setSelectedRowKeys}
        toolbarExtra={
          <DataExchangeActions
            permissionPrefix={purchaseRequisitionAccess.prefix}
            importPermission={purchaseRequisitionAccess.permissions.import}
            onImport={canImport && orgId ? () => setImportOrg(orgId) : undefined}
            exportPermission={purchaseRequisitionAccess.permissions.export}
            exportDisabled={Boolean(exportNotice)}
            exporting={exportMutation.isPending}
            onRetryDownload={exportMutation.retryDownload}
            onExport={(layout) => {
              exportMutation.mutate({
                pageNum: 1,
                pageSize: EXPORT_LIMIT,
                keyword: listQuery.keyword || undefined,
                filters: serializeListFilters(listQuery.columnFilters),
                sortField: listQuery.columnSort?.field,
                sortOrder: listQuery.columnSort?.order,
                ids: selectedRowKeys.length ? selectedRowKeys.map(String) : undefined,
                layout,
              });
            }}
          />
        }
      />
      {canImport && orgId && importOrg === orgId && (
        <BillImportDialog
          key={orgId}
          revision={{
            ...purchaseRevision,
            expectedOrgId: orgId,
          }}
          name="采购申请"
          onCancel={() => setImportOrg(undefined)}
          onImported={async () => {
            clearSelection();
            await refreshEditQueries(queryClient, [
              purchaseRequisitionQueryKeys.lists(),
              purchaseRequisitionQueryKeys.summary(),
            ]);
          }}
        />
      )}
      {draw.dialog}
      {conversion.dialog}
    </>
  );
};

export default PurchaseRequisitionListPage;
