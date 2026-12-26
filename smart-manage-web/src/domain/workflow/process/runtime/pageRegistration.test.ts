import { expect, it, vi } from 'vitest';
import registrations from './pageRegistration';
import { runtimeApi } from './api';
import { monitorAccess } from './monitor/permissions';
import { noticeAccess } from './notice/permissions';

const post = vi.hoisted(() => vi.fn());
vi.mock('@/api/request', () => ({ default: { post } }));

it('任务监控和消息投递记录分别注册列表，查询和操作使用各自的功能权限', async () => {
  const task = registrations.find((entry) => entry.title === '任务监控');
  const notice = registrations.find((entry) => entry.title === '消息投递记录');
  expect(task).toMatchObject({ componentKey: 'workflow/process/task-monitor', pageType: 'LIST' });
  expect(notice).toMatchObject({ componentKey: 'workflow/process/notice', pageType: 'LIST' });
  expect(task!.component).not.toBe(notice!.component);
  expect(task!.featureKey).toBe(monitorAccess.prefix.replaceAll(':', '/'));
  expect(notice!.featureKey).toBe(noticeAccess.prefix.replaceAll(':', '/'));
  post.mockResolvedValue({ data: { data: null } });
  const page = { pageNum: 1, pageSize: 10 };
  const operation = { id: '42', version: 1, reason: '重新处理' };
  await runtimeApi.monitor(page);
  await runtimeApi.notices(page);
  await runtimeApi.reassign({ ...operation, userId: '201' });
  await runtimeApi.retryNotice(operation);
  expect(post.mock.calls.map(([url]) => url)).toEqual(
    [
      monitorAccess.permissions.listPage,
      noticeAccess.permissions.listPage,
      monitorAccess.permissions.reassign,
      noticeAccess.permissions.retry,
    ].map((permission) => '/' + permission.replaceAll(':', '/')),
  );
});
