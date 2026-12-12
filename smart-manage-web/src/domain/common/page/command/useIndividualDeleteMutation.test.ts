import { expect, it, vi } from 'vitest';
import { ApiError } from '@/api/ApiError';
import { deleteIndividually } from './useIndividualDeleteMutation';

it('逐项收集独立提交、明确拒绝和结果待核实项，后续只重试明确失败项', async () => {
  const remove = vi
    .fn()
    .mockResolvedValueOnce(undefined)
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 200001, message: '已提交' }))
    .mockRejectedValueOnce(new ApiError({ source: 'TIMEOUT', message: '超时' }))
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100500, message: '系统异常' }))
    .mockResolvedValueOnce(undefined);
  const result = await deleteIndividually(['done', 'failed', 'timeout', 'server', 'last'], remove);
  expect(result.deletedIds).toEqual(['done', 'last']);
  expect(result.failedIds).toEqual(['failed']);
  expect(result.unknownIds).toEqual(['timeout', 'server']);
  expect(result.firstFailure?.message).toBe('已提交');
  await deleteIndividually(result.failedIds, remove);
  expect(remove.mock.calls.flat()).toEqual([
    'done',
    'failed',
    'timeout',
    'server',
    'last',
    'failed',
  ]);
});

it('带版本的对象也按原快照逐项提交', async () => {
  const remove = vi
    .fn()
    .mockRejectedValueOnce(new ApiError({ source: 'NETWORK', message: '网络异常' }));
  const targets = [
    { id: 'one', version: 2 },
    { id: 'two', version: 3 },
  ];
  const result = await deleteIndividually(targets, remove);
  expect(remove.mock.calls.flat()).toEqual(targets);
  expect(result.unknownIds).toEqual(['one']);
  expect(result.deletedIds).toEqual(['two']);
});

it('已不存在单独统计，不进入重试集合，也不掩盖后续明确失败的原因', async () => {
  const remove = vi
    .fn()
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100404, message: '不存在' }))
    .mockRejectedValueOnce(new ApiError({ source: 'API', apiCode: 100409, message: '已更改' }))
    .mockResolvedValueOnce(undefined);
  const result = await deleteIndividually(['gone', 'changed', 'done'], remove);
  expect(result.missingIds).toEqual(['gone']);
  expect(result.deletedIds).toEqual(['done']);
  expect(result.failedIds).toEqual(['changed']);
  expect(result.unknownIds).toEqual([]);
  expect(result.firstFailure?.message).toBe('数据已被其他请求修改，请刷新后重试');
});
