import { Card } from 'antd';
import { getBlockingQueryError } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import { componentKeys } from '@/domain/common/registry/componentKeys';
import { useMenuNavigation } from '@/pages/workbench/useMenuNavigation';
import { selectIsAdministrator, useUserStore } from '@/stores/user';
import { billDesignApi } from '../billDesign/api';
import { billDesignAccess } from '../billDesign/permissions';
import { billDesignKeys } from '../billDesign/queryKeys';
import type { BillDesignSummary } from '../billDesign/types';

function countDesigns(designs: BillDesignSummary[]) {
  // 草稿版本和发布版本独立递增，只有发布版本为零才能确定单据尚未发布。
  const unpublished = designs.filter((design) => design.publishedVersion === 0).length;
  return { total: designs.length, unpublished, published: designs.length - unpublished };
}

export default function DevelopmentHome({ active }: { active: boolean }) {
  const administrator = useUserStore(selectIsAdministrator);
  const access = usePermissionAccess(administrator ? billDesignAccess.prefix : undefined);
  const canView = administrator && access.can(billDesignAccess.permissions.list);
  const navigate = useMenuNavigation('development');
  const openDesign = navigate('bill_design', componentKeys.billDesign);
  const query = useHomeQuery({
    queryKey: billDesignKeys.list(),
    queryFn: ({ signal }) => billDesignApi.list(signal),
    enabled: active && canView,
    select: countDesigns,
  });
  const error = getBlockingQueryError(query);
  const data = query.data;
  const refresh = () => {
    if (query.isEnabled) void query.refetch();
  };

  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="development" />
      {access.error && (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      )}
      {canView && (
        <HomeCardGrid>
          <Card
            className="sm-app-home-card sm-home-card-span-4"
            title={
              <HomeCardTitle refreshing={query.isFetching} onRefresh={error ? undefined : refresh}>
                单据设计概览
              </HomeCardTitle>
            }
            loading={!data && !error}
          >
            {error && <RequestErrorState error={error} onRetry={refresh} />}
            {!error && data && (
              <HomeMetrics
                items={[
                  {
                    label: '单据设计总数',
                    value: data.total,
                    onClick:
                      openDesign && access.can(billDesignAccess.permissions.catalog)
                        ? () => openDesign({})
                        : undefined,
                  },
                  { label: '未发布草稿', value: data.unpublished, status: 'warning' },
                  { label: '已发布单据', value: data.published, status: 'success' },
                ]}
              />
            )}
          </Card>
        </HomeCardGrid>
      )}
    </div>
  );
}
