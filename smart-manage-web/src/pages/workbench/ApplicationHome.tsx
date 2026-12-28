import { Suspense } from 'react';
import { Card, ConfigProvider, Empty } from 'antd';
import QuickLaunchCard from '@/domain/common/home/QuickLaunchCard';
import { resolveApplicationHome } from './applicationHomeRegistry';
import './ApplicationHome.css';

interface ApplicationHomeProps {
  appNumber: string;
  active: boolean;
}

const ApplicationHome = ({ appNumber, active }: ApplicationHomeProps) => {
  const home = resolveApplicationHome(appNumber, active);
  if (home) {
    return (
      <ConfigProvider card={{ classNames: { title: 'sm-app-home-card-title' } }}>
        <Suspense fallback={<div role="status">正在加载首页…</div>}>{home}</Suspense>
      </ConfigProvider>
    );
  }
  return (
    <div className="sm-app-home">
      <QuickLaunchCard scope="APPLICATION" appNumber={appNumber} />
      <Card className="sm-app-home-card">
        <Empty description="暂无首页内容" />
      </Card>
    </div>
  );
};

export default ApplicationHome;
