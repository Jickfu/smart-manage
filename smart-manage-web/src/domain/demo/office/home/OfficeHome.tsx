import { Button, Card } from 'antd';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { useWorkbenchStore } from '@/stores/workbench';
import { componentKeys } from '../../componentKeys';
import { leaveAccess } from '../leave/permissions';
import { getLeaveSummary } from './api';

function LeaveCard({ active }: { active: boolean }) {
  const access = usePermissionAccess(leaveAccess.prefix);
  const { list, save } = leaveAccess.permissions;
  const query = useHomeQuery({
    // 沿用列表键前缀，删除暂存单后也会使状态摘要失效。
    queryKey: ['demo', 'leave', 'list', 'home-summary'],
    queryFn: getLeaveSummary,
    enabled: active && access.can(list),
  });
  const error = access.error ?? getBlockingQueryError(query);
  if (!access.error && !access.can(list)) return null;
  return (
    <Card
      className="sm-app-home-card sm-home-card-span-4"
      title={
        <HomeCardTitle
          refreshing={query.isFetching}
          onRefresh={query.isEnabled && !error ? () => void query.refetch() : undefined}
        >
          请假申请
        </HomeCardTitle>
      }
      extra={
        !error &&
        access.can(save) && (
          <Button
            type="link"
            size="small"
            onClick={() =>
              useWorkbenchStore.getState().openAddNewTab('office', componentKeys.leaveEdit)
            }
          >
            新建请假申请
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

export default function OfficeHome({ active }: { active: boolean }) {
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="office" />
      <HomeCardGrid>
        <LeaveCard active={active} />
      </HomeCardGrid>
    </div>
  );
}
