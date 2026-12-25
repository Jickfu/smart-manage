import { Button } from 'antd';
import { useListPageQuery } from '@/domain/common/page/list/useListPageQuery';
import { useListSelection } from '@/domain/common/page/list/useListSelection';
import { useBillHistory } from '@/domain/common/bill/useBillHistory';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useUserStore } from '@/stores/user';
import { getBlockingQueryError, isInitialQueryPending } from '@/api/queryErrorFeedback';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import ListPage from '@/domain/common/page/list/ListPage';
import type { PageComponentProps } from '@/domain/common/page/types';
import { OperationType } from '@/domain/common/page/types';
import { useWorkbenchStore } from '@/stores/workbench';
import { componentKeys } from '../../componentKeys';
import { travelApi } from './api';
import type { OfficeListItem, OfficeKind } from './api';
import { travelAccess } from './permissions';
import { expenseAccess } from '../expense/permissions';
import { progressLabel } from '../common/progress';
import '../common/office.css';

export default function OfficeList({
  active,
  appNumber,
  kind,
}: PageComponentProps & { kind: OfficeKind }) {
  const expense = kind === 'expense';
  const applicantId = useUserStore((state) => state.userInfo?.id);
  const access = expense ? expenseAccess : travelAccess;
  const { can } = usePermissionAccess(access.prefix);
  const list = useListPageQuery({
    queryKey: ['demo', kind, 'list'],
    queryFn: ({ pageNum, pageSize, keyword }) =>
      travelApi.list(kind, {
        pageNum,
        pageSize,
        ...(expense ? { sourceNumber: keyword?.trim() } : {}),
      }),
    enabled: active,
  });
  const editable = (row: OfficeListItem) =>
    isStandardBillEditable(row.billStatus) &&
    (expense
      ? can(expenseAccess.permissions.save)
      : row.applicantId === applicantId &&
        (can(travelAccess.permissions.save) || can(travelAccess.permissions.submit)));
  const editKey = expense ? componentKeys.expenseEdit : componentKeys.travelEdit;
  const canReadHistory = !expense && can(travelAccess.permissions.detail);
  const selection = useListSelection(list.records, {
    ...list.selectionScope,
    blocked: list.selectionScope.blocked || !canReadHistory,
  });
  const history = useBillHistory({
    viewKey: 'workflow.approval',
    businessType: 'demo.office.travel',
    active,
    list: true,
    canRead: canReadHistory,
    record: selection.singleSelectedRecord,
    loadHistory: travelApi.rounds,
    onReturn: list.onRefresh,
  });
  return (
    <>
      <div className="sm-office-origin" hidden={Boolean(history.view)}>
        <ListPage<OfficeListItem>
          title={expense ? '差旅报销单' : '出差申请'}
          access={access}
          rowKey="id"
          loading={isInitialQueryPending(list.query)}
          error={getBlockingQueryError(list.query)}
          onRetry={list.onRefresh}
          onRefresh={list.onRefresh}
          selectMode={history.available ? 'checkbox' : undefined}
          selectedRowKeys={selection.selectedRowKeys}
          onSelectChange={selection.setSelectedRowKeys}
          isRowSelectable={(row) => Boolean(row.currentInstanceId)}
          toolbarActions={
            expense ? undefined : [{ builtin: 'add' }, ...history.actions, { builtin: 'refresh' }]
          }
          dataSource={list.records}
          total={list.total}
          pageNum={list.pageNum}
          pageSize={list.pageSize}
          onPageChange={list.onPageChange}
          quickSearchPlaceholder={expense ? '来源出差单号' : undefined}
          filterSummary={list.keyword ? `来源出差单号：${list.keyword}` : undefined}
          onQuickSearch={expense ? list.onSearch : undefined}
          onAddNew={
            expense
              ? undefined
              : () => useWorkbenchStore.getState().openAddNewTab(appNumber, editKey)
          }
          columns={[
            {
              title: '单据编号',
              dataIndex: 'number',
              width: 195,
              ellipsis: true,
              render: (value: string, row) =>
                !can(access.permissions.detail) ? (
                  value
                ) : (
                  <Button
                    type="link"
                    size="small"
                    onClick={() =>
                      useWorkbenchStore
                        .getState()
                        .openBillTab(
                          appNumber,
                          editKey,
                          row.id,
                          editable(row) ? OperationType.EDIT : OperationType.VIEW,
                        )
                    }
                  >
                    {value}
                  </Button>
                ),
            },
            ...(expense
              ? [{ title: '来源出差单号', dataIndex: 'sourceNumber', width: 195, ellipsis: true }]
              : []),
            { title: '出发地', dataIndex: 'departure', width: 110, ellipsis: true },
            { title: '目的地', dataIndex: 'destination', width: 110, ellipsis: true },
            { title: '出差事由', dataIndex: 'reason', ellipsis: true, width: 220 },
            { title: '所属组织', dataIndex: 'orgName', width: 145, ellipsis: true },
            { title: '出差人', dataIndex: 'applicantName', width: 105, ellipsis: true },
            { title: '开始日期', dataIndex: 'startDate', width: 125, ellipsis: true },
            { title: '结束日期', dataIndex: 'endDate', width: 125, ellipsis: true },
            {
              title: '预计费用（元）',
              dataIndex: 'estimatedAmount',
              width: 168,
              align: 'right',
              ellipsis: true,
            },
            ...(expense
              ? [
                  {
                    title: '实际费用（元）',
                    dataIndex: 'actualAmount',
                    width: 168,
                    align: 'right' as const,
                    ellipsis: true,
                  },
                ]
              : [
                  {
                    title: '审批进度',
                    dataIndex: 'progress',
                    width: 225,
                    ellipsis: true,
                    render: progressLabel,
                  },
                ]),
            {
              title: '状态',
              dataIndex: 'billStatus',
              width: 96,
              ellipsis: true,
              render: (value: string) => standardBillStatusCatalog.get(value)?.label ?? value,
            },
          ]}
        />
      </div>
      {history.view}
      {history.dialog}
    </>
  );
}
