import { Button, Card, Table, Tag } from 'antd';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import {
  isStandardBillEditable,
  StandardBillStatus,
  standardBillStatusCatalog,
} from '@/domain/common/bill/billStatus';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { OperationType } from '@/domain/common/page/types';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import { useWorkbenchStore } from '@/stores/workbench';
import { componentKeys } from '../../componentKeys';
import { purchaseRequisitionApi } from '../purchaseRequisition/api';
import { purchaseRequisitionAccess } from '../purchaseRequisition/permissions';
import { purchaseRequisitionQueryKeys } from '../purchaseRequisition/queryKeys';
import type { PurchaseRequisitionListVO } from '../purchaseRequisition/types';

const metricStatus: Record<string, 'processing' | 'success' | undefined> = {
  [StandardBillStatus.SUBMITTED]: 'processing',
  [StandardBillStatus.AUDITED]: 'success',
};

function ProcurementOverview({ active }: { active: boolean }) {
  const access = usePermissionAccess(purchaseRequisitionAccess.prefix);
  const { list, save, submit, detail } = purchaseRequisitionAccess.permissions;
  const canList = access.can(list);
  const navigate = useMenuNavigation('procurement');
  const openList = navigate('purchase_requisition', componentKeys.purchaseRequisition);
  const query = useHomeQuery({
    enabled: active && canList,
    queryKey: purchaseRequisitionQueryKeys.summary(),
    queryFn: purchaseRequisitionApi.homeSummary,
  });
  if (access.error)
    return <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />;
  if (!canList) return null;
  const error = getBlockingQueryError(query);
  if (error)
    return (
      <Card className="sm-app-home-card">
        <RequestErrorState
          title="采购概览加载失败"
          error={error}
          onRetry={() => void query.refetch()}
        />
      </Card>
    );

  const summary = query.data;
  const editKey = componentKeys.purchaseRequisitionEdit;
  const openRequest = (row: PurchaseRequisitionListVO) => {
    // 同一单据复用已打开的页签，暂存单应和从列表打开时一样允许继续办理。
    const editable =
      isStandardBillEditable(row.billStatus) && (access.can(save) || access.can(submit));
    useWorkbenchStore
      .getState()
      .openBillTab(
        'procurement',
        editKey,
        row.id,
        editable ? OperationType.EDIT : OperationType.VIEW,
      );
  };
  return (
    <HomeCardGrid>
      <Card
        className="sm-app-home-card sm-home-card-span-4"
        title={
          <HomeCardTitle
            refreshLabel="刷新采购统计和最近申请"
            refreshing={query.isFetching}
            onRefresh={query.isEnabled ? () => void query.refetch() : undefined}
          >
            采购申请
          </HomeCardTitle>
        }
        extra={
          access.can(save) && (
            <Button
              type="link"
              size="small"
              onClick={() => useWorkbenchStore.getState().openAddNewTab('procurement', editKey)}
            >
              新建采购申请
            </Button>
          )
        }
        loading={!summary}
      >
        {summary && (
          <HomeMetrics
            items={standardBillStatusCatalog.definitions.map(({ value, label }) => ({
              label,
              value: Number(summary.statusCounts[value] ?? 0),
              status: metricStatus[value],
            }))}
          />
        )}
      </Card>
      <Card
        className="sm-app-home-card sm-home-card-span-4"
        title="最近创建的采购申请"
        extra={
          openList && (
            <Button type="link" size="small" onClick={() => openList({})}>
              查看列表
            </Button>
          )
        }
        loading={!summary}
      >
        <Table<PurchaseRequisitionListVO>
          rowKey="id"
          pagination={false}
          size="small"
          dataSource={summary?.recent}
          locale={{ emptyText: '当前数据范围内暂无采购申请' }}
          columns={[
            {
              title: '编号',
              dataIndex: 'number',
              width: 190,
              ellipsis: true,
              render: (number: string, row) =>
                access.can(detail) ? (
                  <Button type="link" size="small" title={number} onClick={() => openRequest(row)}>
                    {number}
                  </Button>
                ) : (
                  number
                ),
            },
            { title: '主题', dataIndex: 'subject', ellipsis: true },
            {
              title: '状态',
              dataIndex: 'billStatus',
              width: 100,
              ellipsis: true,
              render: (value: string) => {
                const status = standardBillStatusCatalog.get(value);
                return status ? <Tag color={status.color}>{status.label}</Tag> : value;
              },
            },
            { title: '业务日期', dataIndex: 'bizDate', width: 120, ellipsis: true },
            { title: '需求日期', dataIndex: 'requiredDate', width: 120, ellipsis: true },
          ]}
        />
      </Card>
    </HomeCardGrid>
  );
}

export default function ProcurementHome({ active }: { active: boolean }) {
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="procurement" />
      <ProcurementOverview active={active} />
    </div>
  );
}
