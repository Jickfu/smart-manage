import { Button } from 'antd';
import { getExportLimitNotice } from '@/domain/common/dataExchange/exportLimit';
import BillExchangeActions from '@/domain/sys/development/billExchange/BillExchangeActions';
import { refreshEditQueries } from '@/domain/common/page/edit/editSavePostCommit';
import { hashKey, useQueryClient } from '@tanstack/react-query';
import ListPage from '@/domain/common/page/list/ListPage';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { useBillConversion } from '@/domain/sys/development/billConversion/runtime/useBillConversion';
import { useBillDraw } from '@/domain/sys/development/billConversion/runtime/useBillDraw';
import { invalidateRelatedBills } from '@/domain/sys/development/billConversion/runtime/queryKeys';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useOfficeAccess } from '../common/useOfficeAccess';
import { useIndividualDeleteMutation } from '@/domain/common/page/command/useIndividualDeleteMutation';
import { formatOperationTargets } from '@/domain/common/component/formatOperationTargets';
import { useOperationConfirm } from '@/domain/common/component/useOperationConfirm';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { useUserStore } from '@/stores/user';
import { OperationType } from '@/domain/common/page/types';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import type { PageComponentProps } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { componentKeys } from '../../componentKeys';
import { leaveApi } from './api';
import type { LeaveListItem } from './api';
import { leaveAccess } from './permissions';
import { leaveQueryKeys } from './queryKeys';
import { progressLabel, workflowStates } from '../common/progress';

/** 代码单据按已登记的对象版本使用交换模板，升级时与提供方一起变更。 */
const leaveRevision = { objectKey: 'demo.office.leave', publishedVersion: 2 };

export default function LeaveListPage(props: PageComponentProps) {
  const applicantId = useUserStore((state) => state.userInfo?.id);
  const orgId = useUserStore((state) => state.userInfo?.currentOrgId);
  const access = useOfficeAccess(leaveAccess, 'list');
  const canRead = access.allowed && access.canView;
  const canExport = canRead && access.can(leaveAccess.permissions.export);
  const canCreate = canRead && access.can(leaveAccess.permissions.save);
  const canImport = canCreate && access.can(leaveAccess.permissions.import);
  const canRemove = access.allowed && access.can(leaveAccess.permissions.delete);
  const confirm = useOperationConfirm();
  const client = useQueryClient();
  const list = useListPageQuery({
    queryKey: leaveQueryKeys.lists(),
    queryFn: leaveApi.listPage,
    enabled: props.active && access.allowed,
  });
  const {
    selectedRecords,
    selectedRowKeys,
    singleSelectedRecord,
    setSelectedRowKeys,
    retainFailed,
    clearSelection,
  } = useListSelection(list.records, {
    ...list.selectionScope,
    blocked: !access.allowed || list.selectionScope.blocked,
    // 转换、历史和删除共用选择列，授权变化后不能继续操作旧的选择。
    key: hashKey([list.selectionScope.key, canRead, canRemove, canExport, orgId]),
  });
  const remove = useIndividualDeleteMutation(
    (row: LeaveListItem) => leaveApi.delete(row.id, row.version),
    retainFailed,
    leaveQueryKeys.detail,
    (ids) => {
      if (ids.length) invalidateRelatedBills(client);
      return client.invalidateQueries({ queryKey: leaveQueryKeys.lists() }, { throwOnError: true });
    },
  );
  const editable = (row: LeaveListItem) =>
    row.applicantId === applicantId && isStandardBillEditable(row.billStatus);
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: leaveRevision.objectKey,
    active: props.active,
    list: true,
    canRead,
    record: singleSelectedRecord,
    loadHistory: leaveApi.workflowRounds,
    onReturn: list.onRefresh,
  });
  const draw = useBillDraw({
    objectKey: leaveRevision.objectKey,
    active: props.active,
    canCreate: canCreate && !getBlockingQueryError(list.query),
  });
  const conversion = useBillConversion({
    objectKey: leaveRevision.objectKey,
    // 原单可以跨组织查看，转换仅允许当前任职组织中的单据。
    record: singleSelectedRecord?.orgId === orgId ? singleSelectedRecord : undefined,
    active: props.active,
    canRead: canRead && !getBlockingQueryError(list.query),
    pushBlocked: list.query.isFetching,
    onPushed: clearSelection,
  });
  // 已提交的记录可以查看历史，但混选时不能悄悄删除其中的暂存单。
  const deletable = (row: LeaveListItem) => canRemove && editable(row) && !row.currentInstanceId;
  const canDelete = selectedRecords.length > 0 && selectedRecords.every(deletable);
  const exportNotice = canExport
    ? getExportLimitNotice(selectedRowKeys.length, list.total)
    : undefined;
  return (
    <>
      <div className="sm-bill-origin" hidden={Boolean(history.view)}>
        <ListPage<LeaveListItem>
          title="请假申请"
          access={leaveAccess}
          rowKey="id"
          loading={access.loading || isInitialQueryPending(list.query) || remove.isPending}
          error={access.error ?? getBlockingQueryError(list.query)}
          onRetry={access.error ? access.refetch : list.onRefresh}
          tableNotice={exportNotice}
          dataSource={access.allowed ? list.records : []}
          total={access.allowed ? list.total : 0}
          pageNum={list.pageNum}
          pageSize={list.pageSize}
          onPageChange={list.onPageChange}
          onRefresh={list.onRefresh}
          onAddNew={() =>
            useWorkbenchStore.getState().openAddNewTab(props.appNumber, componentKeys.leaveEdit)
          }
          toolbarExtra={
            orgId && (canImport || canExport) ? (
              <BillExchangeActions
                revision={{
                  ...leaveRevision,
                  expectedOrgId: orgId,
                }}
                name="请假申请"
                canImport={canImport}
                canExport={canExport}
                params={{ pageNum: 1, pageSize: list.pageSize }}
                ids={selectedRowKeys.map(String)}
                exportDisabled={
                  !!exportNotice || !!getBlockingQueryError(list.query) || list.query.isFetching
                }
                onImported={async () => {
                  clearSelection();
                  await refreshEditQueries(client, [leaveQueryKeys.lists()]);
                }}
              />
            ) : null
          }
          toolbarActions={[
            { builtin: 'add' },
            ...draw.actions,
            ...conversion.actions,
            ...history.actions,
            { builtin: 'refresh' },
            {
              key: 'delete',
              label: '删除',
              permission: leaveAccess.permissions.delete,
              danger: true,
              disabled: !canDelete,
              loading: remove.isPending,
              onClick: () => {
                if (canDelete)
                  void confirm({
                    type: 'delete',
                    title: '删除请假暂存单',
                    description: `${formatOperationTargets(selectedRecords.map((row) => row.number))}\n仅可删除从未提交的本人暂存单，删除后无法恢复，是否继续？`,
                    confirmText: '删除',
                    onConfirm: () => remove.mutateAsync(selectedRecords),
                  });
              },
            },
          ]}
          selectMode="checkbox"
          selectedRowKeys={selectedRowKeys}
          onSelectChange={setSelectedRowKeys}
          isRowSelectable={(row) =>
            canExport ||
            (conversion.available && row.orgId === orgId) ||
            deletable(row) ||
            (history.available && !!row.currentInstanceId)
          }
          columns={[
            {
              ellipsis: true,
              title: '单据编号',
              dataIndex: 'number',
              width: 190,
              render: (value: string, row) =>
                !canRead ? (
                  value
                ) : (
                  <Button
                    type="link"
                    size="small"
                    onClick={() =>
                      useWorkbenchStore
                        .getState()
                        .openBillTab(
                          props.appNumber,
                          componentKeys.leaveEdit,
                          row.id,
                          editable(row) && access.canWrite
                            ? OperationType.EDIT
                            : OperationType.VIEW,
                        )
                    }
                  >
                    {value}
                  </Button>
                ),
            },
            {
              ellipsis: true,
              title: '事由',
              dataIndex: 'reason',
              width: 220,
              render: (value?: string) => (
                <span className="sm-list-cell-text" title={value}>
                  {value}
                </span>
              ),
            },
            { title: '所属组织', dataIndex: 'orgName', width: 145, ellipsis: true },
            { title: '申请人', dataIndex: 'applicantName', width: 105, ellipsis: true },
            { ellipsis: true, title: '开始时间', dataIndex: 'startTime', width: 180 },
            { ellipsis: true, title: '结束时间', dataIndex: 'endTime', width: 180 },
            { ellipsis: true, title: '天数', dataIndex: 'days', width: 80 },
            {
              title: '审批进度',
              dataIndex: 'progress',
              width: 225,
              ellipsis: true,
              render: progressLabel,
            },
            {
              ellipsis: true,
              title: '最近审批结果',
              dataIndex: 'lastOutcome',
              width: 120,
              render: (outcome?: string) => (outcome ? (workflowStates[outcome] ?? outcome) : '—'),
            },
            {
              ellipsis: true,
              title: '状态',
              dataIndex: 'billStatus',
              width: 100,
              render: (value: LeaveListItem['billStatus']) =>
                standardBillStatusCatalog.get(value)?.label ?? value,
            },
          ]}
        />
      </div>
      {history.view}
      {history.dialog}
      {draw.dialog}
      {conversion.dialog}
    </>
  );
}
