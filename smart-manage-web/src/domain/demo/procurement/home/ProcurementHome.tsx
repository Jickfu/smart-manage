import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { purchaseRequisitionAccess } from '../purchaseRequisition/permissions';
import { purchaseRequisitionQueryKeys } from '../purchaseRequisition/queryKeys';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { Card, Empty, Statistic, Table } from 'antd';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { useQuery } from '@tanstack/react-query';
import { standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import { purchaseRequisitionApi } from '../purchaseRequisition/api';
import type { PurchaseRequisitionListVO } from '../purchaseRequisition/types';
import './ProcurementHome.css';

const statusLabels = Object.fromEntries(
  standardBillStatusCatalog.definitions.map(({ value, label }) => [value, label]),
);

const ProcurementHome = () => {
  const access = usePermissionAccess(purchaseRequisitionAccess.prefix);
  const canList = access.can(purchaseRequisitionAccess.permissions.list);
  const summaryQuery = useQuery({
    enabled: canList,
    meta: { errorPresentation: 'local-initial' },
    queryKey: purchaseRequisitionQueryKeys.summary(),
    queryFn: purchaseRequisitionApi.homeSummary,
  });
  if (!canList) {
    return (
      <div className="sm-app-home">
        <QuickLaunchCard scope="APPLICATION" appNumber="procurement" />
        {access.error && (
          <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
        )}
      </div>
    );
  }
  if (getBlockingQueryError(summaryQuery)) {
    return (
      <div className="sm-app-home">
        <QuickLaunchCard scope="APPLICATION" appNumber="procurement" />
        <Card className="sm-app-home-card">
          <RequestErrorState
            title="采购概览加载失败"
            error={summaryQuery.error}
            onRetry={() => void summaryQuery.refetch()}
          />
        </Card>
      </div>
    );
  }
  const summary = summaryQuery.data;
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="procurement" />
      <HomeCardGrid className="sm-procurement-home-statistics">
        {Object.entries(statusLabels).map(([status, label]) => (
          <Card
            key={status}
            className="sm-app-home-card sm-procurement-home-statistic-card"
            loading={summaryQuery.isPending}
          >
            <Statistic title={label} value={summary?.statusCounts[status] ?? 0} />
          </Card>
        ))}
      </HomeCardGrid>
      <Card className="sm-app-home-card" title="最近采购申请" loading={summaryQuery.isPending}>
        {summary?.recent.length ? (
          <Table<PurchaseRequisitionListVO>
            rowKey="id"
            pagination={false}
            size="small"
            dataSource={summary.recent}
            columns={[
              { title: '编号', dataIndex: 'number', width: 190 },
              { title: '主题', dataIndex: 'subject' },
              {
                title: '状态',
                dataIndex: 'billStatus',
                width: 100,
                render: (value: string) => statusLabels[value] ?? value,
              },
              { title: '业务日期', dataIndex: 'bizDate', width: 120 },
            ]}
          />
        ) : (
          <Empty description="当前数据范围内暂无采购申请" />
        )}
      </Card>
    </div>
  );
};

export default ProcurementHome;
