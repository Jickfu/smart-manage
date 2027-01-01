import { renderToString } from 'react-dom/server';
import { expect, it, vi } from 'vitest';
import ApplicationHome from './ApplicationHome';
import { resolveApplicationHome } from './applicationHomeRegistry';

vi.mock('@/domain/common/home/QuickLaunchCard', () => ({ default: () => <div>快速发起</div> }));
vi.mock('./applicationHomeRegistry', () => ({ resolveApplicationHome: vi.fn() }));

it.each([
  ['demo', 'ERP-1'],
  ['demo-v1', 'office'],
  ['Demo', 'office'],
  ['demo', 'a.b'],
])('普通应用编码 %s.%s 不加载设计首页，保留快速发起及空态', (domainNumber, appNumber) => {
  const html = renderToString(
    <ApplicationHome appNumber={appNumber} domainNumber={domainNumber} active />,
  );
  expect(html).toContain('快速发起');
  expect(html).toContain('暂无首页内容');
  expect(html).not.toContain('正在加载首页');
});

it('专属首页优先于已发布编排', () => {
  vi.mocked(resolveApplicationHome).mockReturnValueOnce(<div>专属首页</div>);
  const html = renderToString(<ApplicationHome appNumber="office" domainNumber="demo" active />);
  expect(html).toContain('专属首页');
  expect(html).not.toContain('暂无首页内容');
});
