import { Button, Card, Table, Tag } from 'antd';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { isStandardBillEditable, standardBillStatusCatalog } from '@/domain/common/bill/billStatus';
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
import { expenseAccess } from '../expense/permissions';
import { leaveAccess } from '../leave/permissions';
import { travelApi, type OfficeListItem } from '../travel/api';
import { travelAccess } from '../travel/permissions';
import { getApplicationSummary } from './api';

interface ApplicationCardProps {
  active: boolean;
  kind: 'leave' | 'travel';
  span: 2 | 4;
  access: ReturnType<typeof usePermissionAccess>;
}

function ApplicationCard({ active, kind, span, access }: ApplicationCardProps) {
  const leave = kind === 'leave';
  const title = leave ? '请假申请' : '出差申请';
  const permissions = leave ? leaveAccess.permissions : travelAccess.permissions;
  const editKey = leave ? componentKeys.leaveEdit : componentKeys.travelEdit;
  const query = useHomeQuery({
    // 沿用列表键前缀，删除暂存单后也会使状态摘要失效。
    queryKey: ['demo', kind, 'list', 'home-summary'],
    queryFn: () => getApplicationSummary(kind),
    enabled: active && access.can(permissions.list),
  });
  const error = access.error ?? getBlockingQueryError(query);
  return (
    <Card
      className={`sm-app-home-card sm-home-card-span-${span}`}
      title={
        <HomeCardTitle
          refreshing={query.isFetching}
          onRefresh={query.isEnabled && !error ? () => void query.refetch() : undefined}
        >
          {title}
        </HomeCardTitle>
      }
      extra={
        !error &&
        access.can(permissions.save) && (
          <Button
            type="link"
            size="small"
            onClick={() => useWorkbenchStore.getState().openAddNewTab('office', editKey)}
          >
            新建{title}
          </Button>
        )
      }
      loading={!error && !query.data}
    >
      {error ? (
        <RequestErrorState error={error} onRetry={access.error ? access.refetch : query.refetch} />
      ) : (
        query.data && (
          <HomeMetrics
            items={[
              { label: '暂存', value: Number(query.data.saved) },
              { label: '已提交', value: Number(query.data.submitted), status: 'processing' },
            ]}
          />
        )
      )}
    </Card>
  );
}

function ExpenseCard({ active }: { active: boolean }) {
  const access = usePermissionAccess(expenseAccess.prefix);
  const { list, detail, save } = expenseAccess.permissions;
  const canList = access.can(list);
  const navigate = useMenuNavigation('office');
  const openList = navigate('expense', componentKeys.expense);
  const query = useHomeQuery({
    queryKey: ['demo', 'expense', 'list', 'home-recent'],
    queryFn: () => travelApi.list('expense', { pageNum: 1, pageSize: 5 }),
    enabled: active && canList,
  });
  const error = access.error ?? getBlockingQueryError(query);
  if (!canList && !access.error) return null;
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-4"
      title={
        <HomeCardTitle
          refreshing={query.isFetching}
          onRefresh={query.isEnabled && !error ? () => void query.refetch() : undefined}
        >
          差旅报销草稿
        </HomeCardTitle>
      }
      extra={
        !error &&
        openList && (
          <Button type="link" size="small" onClick={() => openList({})}>
            查看列表
          </Button>
        )
      }
      loading={!error && !query.data}
    >
      {error ? (
        <RequestErrorState error={error} onRetry={access.error ? access.refetch : query.refetch} />
      ) : (
        <Table<OfficeListItem>
          size="small"
          rowKey="id"
          pagination={false}
          dataSource={query.data?.records}
          locale={{ emptyText: '当前数据范围内暂无差旅报销草稿' }}
          columns={[
            { title: '报销单号', dataIndex: 'number', width: 160, ellipsis: true },
            { title: '来源出差单号', dataIndex: 'sourceNumber', width: 160, ellipsis: true },
            { title: '出差人', dataIndex: 'applicantName', width: 90, ellipsis: true },
            {
              title: '行程',
              ellipsis: true,
              render: (_, row) => {
                const route = `${row.departure} → ${row.destination}`;
                return <span title={route}>{route}</span>;
              },
            },
            {
              title: '状态',
              dataIndex: 'billStatus',
              width: 88,
              ellipsis: true,
              render: (value: string) => {
                const status = standardBillStatusCatalog.get(value);
                return status ? <Tag color={status.color}>{status.label}</Tag> : value;
              },
            },
            {
              title: '操作',
              width: 90,
              ellipsis: true,
              hidden: !access.can(detail),
              render: (_, row) => {
                // 报销草稿由获批的出差申请生成，没有独立的新建入口。
                const editable = access.can(save) && isStandardBillEditable(row.billStatus);
                return (
                  <Button
                    type="link"
                    size="small"
                    onClick={() =>
                      useWorkbenchStore
                        .getState()
                        .openBillTab(
                          'office',
                          componentKeys.expenseEdit,
                          row.id,
                          editable ? OperationType.EDIT : OperationType.VIEW,
                        )
                    }
                  >
                    {editable ? '补录费用' : '查看'}
                  </Button>
                );
              },
            },
          ]}
        />
      )}
    </Card>
  );
}

export default function OfficeHome({ active }: { active: boolean }) {
  const leave = usePermissionAccess(leaveAccess.prefix);
  const travel = usePermissionAccess(travelAccess.prefix);
  const showLeave = leave.error || leave.can(leaveAccess.permissions.list);
  const showTravel = travel.error || travel.can(travelAccess.permissions.list);
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="office" />
      <HomeCardGrid>
        {showLeave && (
          <ApplicationCard active={active} kind="leave" access={leave} span={showTravel ? 2 : 4} />
        )}
        {showTravel && (
          <ApplicationCard active={active} kind="travel" access={travel} span={showLeave ? 2 : 4} />
        )}
        <ExpenseCard active={active} />
      </HomeCardGrid>
    </div>
  );
}
