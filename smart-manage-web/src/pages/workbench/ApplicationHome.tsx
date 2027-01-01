import { lazy, Suspense } from 'react';
import { Card, ConfigProvider, Empty } from 'antd';
import { validDesignApplication } from '@/domain/common/registry/publishedIdentity';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { resolveApplicationHome } from './applicationHomeRegistry';
import './ApplicationHome.css';

const ReportHome = lazy(() => import('@/domain/sys/development/report/ReportHome'));

interface ApplicationHomeProps {
  domainNumber?: string;
  appNumber: string;
  active: boolean;
}

const ApplicationHome = ({ domainNumber, appNumber, active }: ApplicationHomeProps) => {
  const home = resolveApplicationHome(appNumber, active);
  if (home) {
    return (
      <ConfigProvider card={{ classNames: { title: 'sm-app-home-card-title' } }}>
        <Suspense fallback={<div role="status">正在加载首页…</div>}>{home}</Suspense>
      </ConfigProvider>
    );
  }
  return (
    <ConfigProvider card={{ classNames: { title: 'sm-app-home-card-title' } }}>
      <div className="sm-app-home">
        <QuickLaunchCard scope="APPLICATION" appNumber={appNumber} />
        {domainNumber && validDesignApplication(domainNumber, appNumber) ? (
          <Suspense fallback={<div role="status">正在加载首页…</div>}>
            <ReportHome application={domainNumber + '.' + appNumber} active={active} />
          </Suspense>
        ) : (
          <Card className="sm-app-home-card">
            <Empty description="暂无首页内容" />
          </Card>
        )}
      </div>
    </ConfigProvider>
  );
};

export default ApplicationHome;
