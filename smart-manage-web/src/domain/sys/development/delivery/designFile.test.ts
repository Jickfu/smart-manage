import { expect, it } from 'vitest';
import { designFileBlob, designFileLimit } from './designFile';

it('按 UTF-8 字节计算设计文件体积，必要时去除缩进并保留字段值', async () => {
  const text = JSON.stringify({ name: '报修' }, null, 2);
  expect(await designFileBlob(text)?.text()).toBe(text);
  const padded = ' '.repeat(designFileLimit) + text;
  expect(await designFileBlob(padded)?.text()).toBe(JSON.stringify({ name: '报修' }));
  expect(
    designFileBlob(JSON.stringify('测'.repeat(Math.ceil(designFileLimit / 3)))),
  ).toBeUndefined();
});
