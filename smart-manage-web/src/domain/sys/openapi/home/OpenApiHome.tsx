import { useQuery } from '@tanstack/react-query';
import { Button, Card, Spin } from 'antd';
import { getBlockingQueryError, resourcePollInterval } from '@/api/queryErrorFeedback';
import {
  RequestErrorDescription,
  RequestErrorState,
} from '@/domain/common/component/RequestErrorState';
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

function Metric({
  title,
  value,
  span,
  error,
  retry,
}: {
  title: string;
  value?: string;
  span: number;
  error?: unknown;
  retry?: () => void;
}) {
  const content =
    value === undefined ? <Spin /> : <strong className="sm-app-home-metric-value">{value}</strong>;
  return (
    <Card className={`sm-app-home-card sm-app-home-metric-card sm-home-card-span-${span}`}>
      <div className="sm-app-home-metric-title">{title}</div>
      {error ? (
        <div className="sm-openapi-metric-error" role="alert">
          <RequestErrorDescription error={error} />
          <Button size="small" onClick={retry}>
            重试
          </Button>
        </div>
      ) : (
        content
      )}
    </Card>
  );
}

export default function OpenApiHome({ active }: { active: boolean }) {
  const access = usePermissionAccess('sys:openapi');
  const showApps = access.can(openApiApplicationAccess.permissions.listPage);
  const showCatalog = access.can(openApiCatalogAccess.permissions.listPage);
  const showTraffic = access.can(openApiInvocationAccess.permissions.listPage);
  const applications = useQuery({
    queryKey: openApiQueryKeys.homeApplications(),
    queryFn: openApiHomeApi.applications,
    enabled: active && showApps,
    meta: { errorPresentation: 'local-initial' },
  });
  const catalog = useQuery({
    queryKey: openApiQueryKeys.homeCatalog(),
    queryFn: openApiHomeApi.catalog,
    enabled: active && showCatalog,
    meta: { errorPresentation: 'local-initial' },
  });
  const traffic = useQuery({
    queryKey: openApiQueryKeys.homeInvocations(),
    queryFn: openApiHomeApi.invocations,
    enabled: active && showTraffic,
    refetchInterval: resourcePollInterval(active && showTraffic ? 60_000 : false),
    meta: { errorPresentation: 'local-initial' },
  });
  const trafficError = getBlockingQueryError(traffic);
  const data = showTraffic && !trafficError ? traffic.data : undefined;
  const total = Number(data?.todayTotal);
  // 调用量和成功率共享一个接口及一半版面。单独授权时将可见指标均分整行。
  const inventoryCount = Number(showApps) + Number(showCatalog);
  const inventorySpan = (showTraffic ? 2 : 4) / Math.max(1, inventoryCount);
  const trafficSpan = inventoryCount ? 1 : 2;
  return (
    <div className="sm-app-home sm-openapi-home">
      <QuickLaunchCard scope="APPLICATION" appNumber="openapi" />
      {access.error ? (
        <RequestErrorState error={access.error} onRetry={() => void access.refetch()} />
      ) : (
        (showApps || showCatalog || showTraffic) && (
          <HomeCardGrid className="sm-openapi-metrics">
            {showApps && (
              <Metric
                title="已启用第三方应用"
                span={inventorySpan}
                value={
                  applications.data && Number(applications.data.enabled).toLocaleString('zh-CN')
                }
                error={getBlockingQueryError(applications)}
                retry={() => void applications.refetch()}
              />
            )}
            {showCatalog && (
              <Metric
                title="已发布 API 版本"
                span={inventorySpan}
                value={catalog.data && Number(catalog.data.published).toLocaleString('zh-CN')}
                error={getBlockingQueryError(catalog)}
                retry={() => void catalog.refetch()}
              />
            )}
            {showTraffic &&
              (trafficError ? (
                <Metric
                  title="调用统计"
                  span={trafficSpan * 2}
                  error={trafficError}
                  retry={() => void traffic.refetch()}
                />
              ) : (
                <>
                  <Metric
                    title="今日调用量"
                    span={trafficSpan}
                    value={data && total.toLocaleString('zh-CN')}
                  />
                  <Metric
                    title="今日成功率"
                    span={trafficSpan}
                    value={
                      data &&
                      (total
                        ? (Number(data.todaySuccess) / total).toLocaleString('zh-CN', {
                            style: 'percent',
                            maximumFractionDigits: 2,
                          })
                        : '—')
                    }
                  />
                </>
              ))}
          </HomeCardGrid>
        )
      )}
      {data && <InvocationCards data={data} />}
    </div>
  );
}
