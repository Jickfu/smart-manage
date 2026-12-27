import { useHomeQuery } from '@/domain/common/home/useHomeQuery';
import { Alert, Card } from 'antd';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import { RequestErrorState } from '@/domain/common/component/RequestErrorState';
import { formatBeijingInstant } from '@/domain/common/component/beijingTime';
import HomeCardTitle from '@/domain/common/home/HomeCardTitle';
import HomeCountCard from '@/domain/common/home/HomeCountCard';
import HomeMetrics from '@/domain/common/home/HomeMetrics';
import HomeRatio from '@/domain/common/home/HomeRatio';
import HomeCardGrid from '@/domain/common/home/HomeCardGrid';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { usePermissionAccess } from '@/domain/common/page/access/usePermissionAccess';
import {
  openApiApplicationAccess,
  openApiCatalogAccess,
  openApiInvocationAccess,
} from '../permissions';
import { openApiQueryKeys } from '../queryKeys';
import { openApiHomeApi } from './api';
import InvocationCards from './InvocationCards';
import './OpenApiHome.css';

export default function OpenApiHome({ active }: { active: boolean }) {
  const access = usePermissionAccess('sys:openapi');
  const showApps = access.can(openApiApplicationAccess.permissions.listPage);
  const showCatalog = access.can(openApiCatalogAccess.permissions.listPage);
  const showTraffic = access.can(openApiInvocationAccess.permissions.listPage);
  const applications = useHomeQuery({
    queryKey: openApiQueryKeys.homeApplications(),
    queryFn: openApiHomeApi.applications,
    select: (data) => Number(data.enabled),
    enabled: active && showApps,
  });
  const catalog = useHomeQuery({
    queryKey: openApiQueryKeys.homeCatalog(),
    queryFn: openApiHomeApi.catalog,
    select: (data) => Number(data.published),
    enabled: active && showCatalog,
  });
  const traffic = useHomeQuery({
    queryKey: openApiQueryKeys.homeInvocations(),
    queryFn: openApiHomeApi.invocations,
    enabled: active && showTraffic,
    refetchInterval: resourcePollInterval(active && showTraffic ? 60_000 : false),
  });
  const trafficError = getBlockingQueryError(traffic);
  const data = showTraffic && !trafficError ? traffic.data : undefined;
  const refreshTraffic = () => {
    if (traffic.isEnabled) void traffic.refetch();
  };
  const showInventory = showApps || showCatalog;
  const span = showInventory && showTraffic ? 2 : 4;
  return (
    <div className="sm-app-home sm-openapi-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="openapi" />
      {access.error ? (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      ) : (
        (showInventory || showTraffic) && (
          <HomeCardGrid>
            <HomeCountCard
              title="接入概况"
              span={span}
              items={[
                { label: '已启用第三方应用', query: applications },
                { label: '已发布 API 版本', query: catalog },
              ]}
            />
            {showTraffic && (
              <Card
                className={`sm-app-home-card sm-home-card-span-${span}`}
                title={
                  <HomeCardTitle
                    refreshLabel="刷新调用统计、趋势、排行与失败记录"
                    refreshing={traffic.isFetching}
                    onRefresh={trafficError ? undefined : refreshTraffic}
                  >
                    今日调用
                  </HomeCardTitle>
                }
                loading={!data && !trafficError}
              >
                {trafficError && (
                  <RequestErrorState error={trafficError} onRetry={refreshTraffic} />
                )}
                {data && (
                  <HomeMetrics
                    items={[
                      { label: '调用次数', value: Number(data.todayTotal) },
                      {
                        label: '成功率',
                        value: (
                          <HomeRatio
                            label="今日成功率"
                            count={Number(data.todaySuccess)}
                            total={Number(data.todayTotal)}
                          />
                        ),
                      },
                    ]}
                  />
                )}
              </Card>
            )}
          </HomeCardGrid>
        )
      )}
      {data && traffic.isRefetchError && (
        <Alert
          type="warning"
          showIcon
          title={`调用统计刷新失败，当前显示 ${formatBeijingInstant(new Date(traffic.dataUpdatedAt))} 的上次结果`}
        />
      )}
      {data && <InvocationCards data={data} />}
    </div>
  );
}
