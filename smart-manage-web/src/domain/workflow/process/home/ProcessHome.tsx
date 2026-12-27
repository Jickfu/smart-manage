import type { QueryKey } from '@tanstack/react-query';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCountCard from '@/domain/common/home/HomeCountCard';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { serializeListFilters } from '@/domain/common/page/list/listQuery';
import type { ListPageQueryParams } from '@/domain/common/page/list/useListPageQuery';
import { runtimeApi, runtimeKeys } from '../runtime/api';
import { monitorAccess } from '../runtime/monitor/permissions';
import { noticeAccess } from '../runtime/notice/permissions';
import { instanceAccess } from '../runtime/permissions';
import type { InstanceStatus, NoticeStatus, TaskStatus } from '../runtime/types';

// 读取管理列表按状态筛选后的总数，个人待办具有不同的授权范围。
function useStatusCount(
  prefix: QueryKey,
  list: (params: ListPageQueryParams) => Promise<{ total: number }>,
  status: InstanceStatus | TaskStatus | NoticeStatus,
  enabled: boolean,
) {
  return useHomeQuery({
    queryKey: [...prefix, 'home', status],
    enabled,
    queryFn: () =>
      list({
        pageNum: 1,
        pageSize: 1,
        filters: serializeListFilters([
          { field: 'status', type: 'enum', operator: 'IN', values: [status] },
        ]),
      }),
    select: (page) => Number(page.total),
  });
}

const instances = (params: ListPageQueryParams) => runtimeApi.instances('instance', params);

export default function ProcessHome({ active }: { active: boolean }) {
  const access = usePermissionAccess('workflow:process');
  const canViewInstances = access.can(instanceAccess.permissions.listPage);
  const canViewTasks = access.can(monitorAccess.permissions.listPage);
  const canViewNotices = access.can(noticeAccess.permissions.listPage);
  const running = useStatusCount(
    runtimeKeys.instances('instance'),
    instances,
    'RUNNING',
    active && canViewInstances,
  );
  const suspended = useStatusCount(
    runtimeKeys.instances('instance'),
    instances,
    'SUSPENDED',
    active && canViewInstances,
  );
  const tasks = useStatusCount(
    runtimeKeys.monitor,
    runtimeApi.monitor,
    'TODO',
    active && canViewTasks,
  );
  const notices = useStatusCount(
    runtimeKeys.notices,
    runtimeApi.notices,
    'FAILED',
    active && canViewNotices,
  );
  const span = canViewInstances && (canViewTasks || canViewNotices) ? 2 : 4;
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="process" />
      {access.error ? (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      ) : (
        <HomeCardGrid>
          <HomeCountCard
            title="流程实例"
            span={span}
            items={[
              { label: '运行中', query: running, status: 'processing' },
              { label: '已挂起', query: suspended, status: 'warning' },
            ]}
          />
          <HomeCountCard
            title="任务与消息"
            span={span}
            items={[
              { label: '待处理任务', query: tasks },
              { label: '消息投递失败', query: notices, status: 'error' },
            ]}
          />
        </HomeCardGrid>
      )}
    </div>
  );
}
