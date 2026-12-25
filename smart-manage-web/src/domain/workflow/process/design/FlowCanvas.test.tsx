// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { beforeEach, afterEach, describe, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { FlowCanvas } from './FlowCanvas';
import { createEdge, newDraft } from './model';
import type { FlowModel } from './types';

// 只替换依赖 SVG 布局的 X6 边界，验证页签重绘前后事件对应的业务模型。
const graph = vi.hoisted(() => ({
  events: new Map<string, (event: unknown) => void>(),
  renderLabel: vi.fn(),
  reset: vi.fn(),
  fit: vi.fn(),
  dispose: vi.fn(),
}));
vi.mock('@antv/x6', () => ({
  Graph: class {
    constructor(options: { onEdgeLabelRendered: (event: unknown) => () => void }) {
      graph.renderLabel = vi.fn(options.onEdgeLabelRendered);
    }
    on(type: string, callback: (event: unknown) => void) {
      graph.events.set(type, callback);
    }
    createNode(node: unknown) {
      return node;
    }
    createEdge(edge: unknown) {
      return edge;
    }
    resetCells = graph.reset;
    zoomToFit = graph.fit;
    translateBy = vi.fn();
    dispose = graph.dispose;
  },
}));

describe('流程画布', () => {
  let root: Root;
  let host: HTMLDivElement;
  beforeEach(() => {
    installJsdomBrowserStubs();
    host = document.createElement('div');
    root = createRoot(host);
  });
  afterEach(() => {
    act(() => root.unmount());
    graph.events.clear();
    vi.clearAllMocks();
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
  });
  it('点击连线和文字选择同一条线，卸载后移除文字事件', () => {
    const { model } = newDraft();
    const edge = model.edges[1]!;
    edge.label = '超过三天';
    const select = vi.fn();
    act(() =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <FlowCanvas model={model} onSelect={select} />
        </ConfigProvider>,
      ),
    );
    const container = document.createElement('span');
    const release = graph.renderLabel({ container, edge });
    graph.events.get('cell:click')!({ cell: edge });
    container.click();
    release();
    container.click();
    expect(select.mock.calls).toEqual([[edge.id], [edge.id]]);
    const render = graph.reset.mock.lastCall![0];
    expect(render.at(-1).labels[0].attrs.label).toMatchObject({
      text: '超过三天',
      pointerEvents: 'all',
    });
    expect(render.at(-1).tools).toBeUndefined();
    act(() => root.render(null));
    expect(graph.dispose).toHaveBeenCalledOnce();
  });
  it('自适应跟随容器尺寸，手动缩放或平移后保持视角，点击适应画布恢复跟随', () => {
    vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(740);
    vi.spyOn(Element.prototype, 'clientHeight', 'get').mockReturnValue(440);
    // zoomToFit 内部同步派发缩放与平移，不应把它们误判为手动操作。
    graph.fit.mockImplementation(() => {
      graph.events.get('scale')!({});
      graph.events.get('translate')!({});
    });
    act(() =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true }}>
          <FlowCanvas model={newDraft().model} />
        </ConfigProvider>,
      ),
    );
    graph.events.get('resize')!({});
    expect(graph.fit).toHaveBeenCalledTimes(2);
    graph.events.get('scale')!({});
    graph.events.get('resize')!({});
    expect(graph.fit).toHaveBeenCalledTimes(2);
    act(() =>
      Array.from(host.querySelectorAll('button'))
        .find((item) => item.textContent === '适应画布')!
        .click(),
    );
    graph.events.get('resize')!({});
    expect(graph.fit).toHaveBeenCalledTimes(4);
    graph.events.get('translate')!({});
    graph.events.get('resize')!({});
    expect(graph.fit).toHaveBeenCalledTimes(4);
    graph.fit.mockReset();
  });
  it('拖动连线更改端点后，保留编辑后的文字、条件和连接点', () => {
    const { model } = newDraft();
    const onChange = vi.fn<(value: FlowModel) => void>();
    const render = (value: FlowModel) =>
      act(() =>
        root.render(
          <ConfigProvider theme={{ zeroRuntime: true }}>
            <FlowCanvas model={value} onChange={onChange} />
          </ConfigProvider>,
        ),
      );
    render(model);
    const saved = structuredClone(model);
    const edge = saved.edges[1]!;
    edge.condition = { logic: 'AND', rules: [{ field: 'days', operator: 'GT', value: '3' }] };
    render(saved);
    expect(graph.reset.mock.lastCall![0].at(-1).labels[0].attrs.label.text).toBe('条件分支');
    edge.label = '分管领导';
    render({ ...saved });
    graph.events.get('edge:connected')!({
      edge: {
        id: edge.id,
        getSourceCellId: () => model.nodes[0]!.id,
        getTargetCellId: () => edge.target,
        getSourcePortId: () => 'bottom',
        getTargetPortId: () => 'left',
      },
    });
    const next = onChange.mock.lastCall![0];
    expect(next.edges).toHaveLength(2);
    expect(next.edges[1]).toEqual({
      ...edge,
      source: model.nodes[0]!.id,
      sourcePort: 'bottom',
      targetPort: 'left',
    });
    expect(model.edges[1]?.label).toBe('');
    render(next);
    expect(graph.reset.mock.lastCall![0].at(-1)).toMatchObject({
      source: { cell: model.nodes[0]!.id, port: 'bottom' },
      target: { cell: edge.target, port: 'left' },
    });
  });
  it('同列及同排跨节点线优先绕行，指定连接点和手工折点不被自动布局覆盖', () => {
    const { model } = newDraft();
    const edge = createEdge(model, model.nodes[0]!.id, model.nodes[2]!.id);
    edge.label = '其他';
    model.edges.push(edge);
    function renderRouter() {
      act(() =>
        root.render(
          <ConfigProvider theme={{ zeroRuntime: true }}>
            <FlowCanvas model={structuredClone(model)} />
          </ConfigProvider>,
        ),
      );
      return graph.reset.mock.lastCall![0].at(-1).router;
    }
    const centers = model.nodes.map((node) => node.x + (node.type === 'approval' ? 73 : 41));
    expect(new Set(centers).size).toBe(1);
    expect(model.nodes.map((node) => node.y)).toEqual([40, 160, 294]);
    expect(renderRouter().args.startDirections).toEqual(['left', 'right']);
    // 以前保存的横向图保留原布局，同样需要支持绕行。
    model.nodes.forEach((node, index) => Object.assign(node, { x: 40 + index * 190, y: 120 }));
    expect(renderRouter()).toMatchObject({
      name: 'manhattan',
      args: { startDirections: ['top', 'bottom'], endDirections: ['top', 'bottom'] },
    });
    edge.sourcePort = 'bottom';
    expect(renderRouter().args.startDirections).toBeUndefined();
    edge.vertices = [{ x: 110, y: 240 }];
    expect(renderRouter()).toBe('normal');
  });
});
