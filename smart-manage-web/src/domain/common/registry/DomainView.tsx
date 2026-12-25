import { createElement, Suspense, type ReactNode } from 'react';
import { Button, Empty, Spin } from 'antd';
import { getDomainView } from './domainExtensions';
import type { DomainViewProps } from './domainExtensions';
export function DomainView({
  viewKey,
  fallback,
  ...props
}: DomainViewProps & { viewKey: string; fallback?: ReactNode }) {
  const View = getDomainView(viewKey);
  return View ? (
    <Suspense fallback={<Spin />}>{createElement(View, props)}</Suspense>
  ) : (
    (fallback ?? (
      <Empty description="对应业务模块未安装或未提供此页面">
        {props.onBack && (
          <Button type="primary" onClick={props.onBack}>
            返回
          </Button>
        )}
      </Empty>
    ))
  );
}
