// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { expect, it, onTestFinished, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { numberingExample, readableNumbering, type BillNumbering } from '../billRuntime/numbering';
import { newDefinition } from './model';
import NumberingSettings from './NumberingSettings';

const rule: BillNumbering = {
  source: 'MANAGED',
  scopeType: 'ORG',
  resetPeriod: 'MONTH',
  startValue: 9,
  segments: [
    { sort: 1, segmentType: 'FIXED', value: 'CCSQ', separator: '' },
    { sort: 2, segmentType: 'DATE', value: 'bill.bizDate', format: 'yyyyMM', separator: '-' },
    { sort: 3, segmentType: 'SEQUENCE', length: 6, separator: '' },
  ],
};

it('规则示例采用北京时间且不读取计数器，资料全局范围和导入结构单独检查', () => {
  vi.useFakeTimers();
  onTestFinished(() => {
    vi.useRealTimers();
  });
  vi.setSystemTime(new Date('2026-12-31T16:20:00Z'));
  expect(numberingExample(rule)).toEqual('CCSQ202701-000009');
  expect(numberingExample({ source: 'LOCAL' })).toContain('本地');
  expect(readableNumbering(rule)).toBe(true);
  expect(readableNumbering(rule, true)).toBe(false);
  expect(readableNumbering({ ...rule, segments: [null] })).toBe(false);
  expect(readableNumbering({ ...rule, source: 'LOCAL' })).toBe(false);
  expect(readableNumbering({ ...rule, scopeType: 'GLOBAL' }, true)).toBe(true);
});

it('设计器与编号规则共用明细操作，取消不修改设计，确定只传递规则定义', async () => {
  installJsdomBrowserStubs();
  const container = document.createElement('div');
  document.body.append(container);
  const root = createRoot(container);
  onTestFinished(async () => {
    await act(async () => root.unmount());
    container.remove();
  });
  const definition = newDefinition('demo.trip_lab', 'travel', '出差申请', 't_demo_trip_lab_travel');
  definition.numbering = rule;
  const change = vi.fn();
  await act(async () =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <App>
          <NumberingSettings definition={definition} onChange={change} />
        </App>
      </ConfigProvider>,
    ),
  );
  const click = async (name: string) => {
    const button = [...document.querySelectorAll('button')].find(
      (item) => item.textContent?.replace(/\s/g, '') === name,
    );
    expect(button).toBeDefined();
    await act(async () => button!.click());
  };
  await click('配置规则');
  expect(document.body.textContent).toContain('业务日期');
  expect(document.body.textContent).toContain(numberingExample(rule));
  await click('添加格式段');
  await click('取消');
  expect(change).not.toHaveBeenCalled();
  await click('配置规则');
  await click('确定');
  expect(change).toHaveBeenCalledWith(rule);
});
