// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import SmChart from './SmChart';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';

const chart = vi.hoisted(() => ({ setOption: vi.fn(), resize: vi.fn(), dispose: vi.fn() }));
const initialize = vi.hoisted(() => vi.fn(() => chart));
vi.mock('echarts/core', () => ({ init: initialize }));
vi.mock('./echartsRegistry', () => ({}));

it('隐藏首页延迟到第一次获得尺寸时初始化，恢复后使用最新数据且刷新不重建图表', async () => {
  installJsdomBrowserStubs();
  let measure!: () => void;
  const disconnect = vi.fn();
  vi.stubGlobal(
    'ResizeObserver',
    class {
      constructor(callback: () => void) {
        measure = callback;
      }
      observe() {}
      disconnect = disconnect;
    },
  );
  const container = document.createElement('div');
  const root = createRoot(container);
  const render = (value: number) =>
    act(async () =>
      root.render(
        <SmChart option={{ series: [{ type: 'bar', data: [value] }] }} ariaLabel="趋势" />,
      ),
    );
  try {
    await render(1);
    measure();
    await render(2);
    expect(initialize).not.toHaveBeenCalled();
    const element = container.querySelector('.sm-chart')!;
    let width = 360;
    Object.defineProperties(element, {
      clientWidth: { get: () => width },
      clientHeight: { value: 200 },
    });
    measure();
    expect(initialize).toHaveBeenCalledOnce();
    expect(chart.setOption.mock.calls.at(-1)?.[0].series[0].data).toEqual([2]);
    width = 0;
    measure();
    expect(chart.resize).not.toHaveBeenCalled();
    width = 380;
    measure();
    expect(chart.resize).toHaveBeenCalledOnce();
    await render(3);
    expect(initialize).toHaveBeenCalledOnce();
    expect(chart.setOption.mock.calls.at(-1)?.[0].series[0].data).toEqual([3]);
  } finally {
    await act(async () => root.unmount());
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  }
  expect(disconnect).toHaveBeenCalledOnce();
  expect(chart.dispose).toHaveBeenCalledOnce();
});
