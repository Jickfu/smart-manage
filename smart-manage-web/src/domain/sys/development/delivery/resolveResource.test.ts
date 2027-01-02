import { afterEach, expect, it, vi } from 'vitest';
import { billConversionApi } from '../billConversion/api';
import { appWorkspaceApi } from '../appWorkspace/api';
import type { WorkspaceResource } from '../appWorkspace/types';
import { resolveResource } from './resolveResource';

afterEach(() => vi.restoreAllMocks());

const published: WorkspaceResource = {
  kind: 'RULE',
  application: 'demo.source',
  resourceId: '4',
  number: 'supply',
  name: '生成订单',
  status: 'PUBLISHED',
  publishedVersion: '1',
};

it('按应用、编码、资源类型、正式版复核稳定身份，同名资源不作为替代', async () => {
  const list = vi
    .spyOn(appWorkspaceApi, 'listPage')
    .mockImplementation(async ({ pageNum, pageSize }) => ({
      pageNum,
      pageSize,
      total: 101,
      records:
        pageNum === 1
          ? [
              { ...published, number: 'supply_detail' },
              { ...published, kind: 'FLOW' },
              { ...published, application: 'demo.third' },
            ]
          : [published],
    }));
  await expect(resolveResource('demo.source', 'RULE', 'supply', 1)).resolves.toEqual(published);
  expect(list).toHaveBeenCalledTimes(2);
  await expect(resolveResource('demo.source', 'RULE', 'supply', 2)).rejects.toThrow('资源已换版');
});

it('跨应用转换规则按源单所在工作台复核权限、编码和规则身份', async () => {
  const rule = {
    id: '4',
    sourceKey: 'demo.source.order',
    targetKey: 'demo.target.order',
    version: 3,
    publishedVersion: 1,
    number: 'supply',
    name: '生成订单',
    changed: false,
    sourceVersion: 1,
    targetVersion: 1,
  };
  const rules = vi
    .spyOn(billConversionApi, 'listPage')
    .mockResolvedValue({ pageNum: 1, pageSize: 100, total: 1, records: [rule], routes: [] });
  vi.spyOn(appWorkspaceApi, 'listPage').mockImplementation(
    async ({ application, pageNum, pageSize }) => ({
      pageNum,
      pageSize,
      total: 1,
      records: application === 'demo.source' ? [published] : [],
    }),
  );
  await expect(resolveResource('demo.target', 'RULE', 'supply', 1)).resolves.toEqual(published);
  rules.mockResolvedValue({
    pageNum: 1,
    pageSize: 100,
    total: 1,
    records: [{ ...rule, id: '5' }],
    routes: [],
  });
  await expect(resolveResource('demo.target', 'RULE', 'supply', 1)).rejects.toThrow('当前无权查看');
});

it('定位期间切换任务，旧响应不再打开原资源', async () => {
  const abort = new AbortController();
  vi.spyOn(appWorkspaceApi, 'listPage').mockImplementation(async ({ pageNum, pageSize }) => {
    abort.abort();
    return { pageNum, pageSize, total: 1, records: [published] };
  });
  await expect(
    resolveResource('demo.source', 'RULE', 'supply', 1, abort.signal),
  ).rejects.toMatchObject({ name: 'AbortError' });
});
