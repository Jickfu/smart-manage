import { useEffect, useLayoutEffect, useRef } from 'react';
import { Button } from 'antd';
import { Graph, type Edge } from '@antv/x6';
import type { FlowEdge, FlowModel, FlowNode, Trace } from './types';
import {
  createEdge,
  createNode,
  edgeText,
  nodeNames,
  nodeSize,
  palette,
  type PaletteType,
} from './model';
import './flow.css';

interface CanvasProps {
  model: FlowModel;
  selected?: string;
  onChange?: (model: FlowModel, focusId?: string) => void;
  onSelect?: (id?: string) => void;
  trace?: Partial<Trace>;
  currentNodeId?: string;
}
const nodeColors: Record<FlowNode['type'], string> = {
  start: '#178557',
  end: '#c95250',
  approval: '#2667bd',
  gateway: '#bd7917',
  manual: '#5762ad',
  message: '#158483',
  script: '#7d51b5',
  service: '#577591',
};
const directions = ['top', 'left', 'right', 'bottom'] as const;

function edgeRouter(edge: FlowEdge, nodes: FlowNode[]) {
  // 手工折点只按原位置连接，避免自动路由覆盖用户布局。
  if (edge.vertices?.length) return 'normal';
  const router = { name: 'manhattan' as const, args: { padding: 24 } };
  const source = nodes.find((node) => node.id === edge.source);
  const target = nodes.find((node) => node.id === edge.target);
  if (!source || !target || edge.sourcePort || edge.targetPort) return router;
  // 同排或同列的跨节点分支从侧面引出，避免和直达相邻节点的短线共用可点击的起止线段。
  const between = (value: number, first: number, second: number) =>
    value > Math.min(first, second) && value < Math.max(first, second);
  const horizontal =
    source.y === target.y &&
    nodes.some((node) => node.y === source.y && between(node.x, source.x, target.x));
  const centerX = (node: FlowNode) => node.x + nodeSize(node.type).width / 2;
  const vertical = nodes.some(
    (node) =>
      between(node.y, source.y, target.y) &&
      ((source.x === target.x && node.x === source.x) ||
        (centerX(source) === centerX(target) && centerX(node) === centerX(source))),
  );
  if (!horizontal && !vertical) return router;
  const sides = horizontal ? ['top', 'bottom'] : ['left', 'right'];
  return { ...router, args: { ...router.args, startDirections: sides, endDirections: sides } };
}
function drawableNode(
  node: FlowNode,
  editable: boolean,
  selected: boolean,
  passed: boolean,
  active: boolean,
) {
  const simple = node.type === 'start' || node.type === 'end';
  const decision = node.type === 'gateway';
  const color = selected
    ? '#0e5fd8'
    : active
      ? '#ca7600'
      : passed
        ? '#168556'
        : nodeColors[node.type];
  const name =
    node.type === 'approval' && ['ALL', 'RATIO'].includes(node.mode ?? '')
      ? '会审'
      : nodeNames[node.type];
  const text = (active ? '● ' : passed ? '✓ ' : '') + (node.name || name);
  const { width, height } = nodeSize(node.type);
  return {
    id: node.id,
    x: node.x,
    y: node.y,
    width,
    height,
    zIndex: 2,
    shape: decision ? 'polygon' : 'rect',
    attrs: {
      body: {
        ...(decision
          ? { refPoints: '0,40 60,0 120,40 60,80' }
          : { rx: simple ? 22 : 6, ry: simple ? 22 : 6 }),
        stroke: color,
        strokeWidth: selected || active ? 2.5 : 1.5,
        fill: selected ? '#eef5ff' : active ? '#fff6e4' : passed ? '#edf9f0' : '#fff',
      },
      label: {
        text,
        textWrap: { width: decision ? 84 : -14, height: -8, ellipsis: true },
        fontSize: 12,
        fontWeight: 500,
        fill: color,
        title: text,
      },
    },
    ports: {
      groups: Object.fromEntries(
        directions.map((direction) => [
          direction,
          {
            position: direction,
            attrs: {
              circle: {
                r: 4,
                magnet: editable,
                visibility: editable ? 'visible' : 'hidden',
                stroke: color,
                fill: '#fff',
                strokeWidth: 1.4,
              },
            },
          },
        ]),
      ),
      items: directions.map((direction) => ({ id: direction, group: direction })),
    },
  };
}

export function FlowCanvas(props: CanvasProps) {
  const { model, selected, trace, currentNodeId } = props;
  const editable = Boolean(props.onChange);
  const host = useRef<HTMLDivElement>(null);
  const graphRef = useRef<Graph | null>(null);
  const autoFit = useRef(true);
  const fitView = useRef<(() => void) | null>(null);
  const live = useRef(props);
  useLayoutEffect(() => {
    live.current = props;
  });
  // 图实例与页签同寿命。事件始终使用最新草稿，不能用图形层数据替换业务模型。
  useEffect(() => {
    if (!host.current) return;
    const graph = new Graph({
      container: host.current,
      autoResize: true,
      async: false,
      grid: { size: 10, visible: true, type: 'dot', args: { color: '#ccd5e1', thickness: 1 } },
      panning: { enabled: true },
      scaling: { min: 0.2, max: 2 },
      mousewheel: { enabled: true, modifiers: ['ctrl', 'meta'], zoomAtMousePosition: true },
      interacting: editable ? { edgeLabelMovable: false } : false,
      connecting: {
        allowBlank: false,
        allowLoop: false,
        allowEdge: false,
        allowNode: true,
        allowPort: true,
        snap: true,
        validateConnection: ({ sourceCell, targetCell }) => {
          const nodes = live.current.model.nodes;
          return Boolean(
            sourceCell &&
            targetCell &&
            sourceCell.id !== targetCell.id &&
            nodes.some((node) => node.id === sourceCell.id && node.type !== 'end') &&
            nodes.some((node) => node.id === targetCell.id && node.type !== 'start'),
          );
        },
      },
      // 独立的标签事件确保点击文字和线段定位到同一条业务连线。
      onEdgeLabelRendered: ({ edge, container }) => {
        const selectLabel = (event: Event) => {
          event.stopPropagation();
          live.current.onSelect?.(edge.id);
        };
        container.addEventListener('click', selectLabel);
        return () => container.removeEventListener('click', selectLabel);
      },
    });
    graphRef.current = graph;
    // X6 在容器尺寸更新后触发 resize。手动平移或缩放后保留用户视角，点击“适应画布”再恢复跟随。
    let fitting = false;
    const fit = () => {
      autoFit.current = true;
      if (!host.current?.clientWidth || !host.current.clientHeight) return;
      fitting = true;
      try {
        // X6 按整个视口居中，给左下角缩放工具留出 56px 后需将中心上移 16px。
        graph.zoomToFit({ padding: { top: 24, right: 24, bottom: 56, left: 24 }, maxScale: 1 });
        graph.translateBy(0, -16);
      } finally {
        fitting = false;
      }
    };
    const changeViewport = () => {
      if (!fitting) autoFit.current = false;
    };
    fitView.current = fit;
    graph.on('scale', changeViewport);
    graph.on('translate', changeViewport);
    graph.on('resize', () => {
      if (autoFit.current && !fitting) fit();
    });
    graph.on('blank:click', () => live.current.onSelect?.());
    graph.on('cell:click', ({ cell }) => live.current.onSelect?.(cell.id));
    graph.on('node:moved', ({ node }) => {
      const { onChange, model } = live.current;
      const point = node.position();
      onChange?.(
        {
          ...model,
          nodes: model.nodes.map((item) =>
            item.id === node.id ? { ...item, x: point.x, y: point.y } : item,
          ),
        },
        node.id,
      );
    });
    graph.on('edge:connected', ({ edge }) => {
      const { onChange, model } = live.current;
      const source = edge.getSourceCellId(),
        target = edge.getTargetCellId();
      if (!source || !target) return;
      const existing = model.edges.find((item) => item.id === edge.id);
      // 图形的连接点与业务目标分开存放，重画或回看已发布版本时仍保留用户选定的连线方向。
      const next = {
        ...(existing ?? createEdge(model, source, target)),
        source,
        target,
        sourcePort: edge.getSourcePortId(),
        targetPort: edge.getTargetPortId(),
      };
      onChange?.(
        {
          ...model,
          edges: existing
            ? model.edges.map((item) => (item.id === edge.id ? next : item))
            : [...model.edges, next],
        },
        next.id,
      );
    });
    const saveVertices = (edge: Edge) => {
      const { onChange, model } = live.current;
      const existing = model.edges.find((item) => item.id === edge.id);
      if (!existing || !onChange) return;
      const vertices = edge.getVertices().map(({ x, y }) => ({ x, y }));
      if (JSON.stringify(vertices) !== JSON.stringify(existing.vertices ?? []))
        onChange({
          ...model,
          edges: model.edges.map((item) => (item.id === edge.id ? { ...item, vertices } : item)),
        });
    };
    // X6 折点工具会截断鼠标事件。新增、移动都在 move-vertex 结束时提交一次，
    // 避免拖动途中重绘或生成多次撤销。双击移除直接同步，整条线平移等到鼠标抬起。
    graph.on('edge:batch:stop', ({ edge, name }) => {
      if (name === 'move-vertex') saveVertices(edge);
    });
    graph.on('edge:change:vertices', ({ edge, options }) => {
      if (options.ui && !options.toolId && !options.translateBy) saveVertices(edge);
    });
    graph.on('edge:mouseup', ({ edge }) => saveVertices(edge));
    return () => {
      graphRef.current = null;
      fitView.current = null;
      graph.dispose();
    };
  }, [editable]);
  useEffect(() => {
    const graph = graphRef.current;
    if (!graph) return;
    const cells = model.nodes.map((node) =>
      graph.createNode(
        drawableNode(
          node,
          editable,
          selected === node.id,
          Boolean(trace?.nodeIds?.includes(node.id)),
          node.id === currentNodeId,
        ),
      ),
    );
    const edges = model.edges.map((edge) => {
      const active = edge.id === selected,
        passed = trace?.edgeIds?.includes(edge.id);
      const color = active ? '#0e5fd8' : passed ? '#168556' : '#738299';
      const text = edgeText(edge);
      return graph.createEdge({
        id: edge.id,
        source: { cell: edge.source, port: edge.sourcePort },
        target: { cell: edge.target, port: edge.targetPort },
        zIndex: 1,
        connector: { name: 'rounded' },
        router: edgeRouter(edge, model.nodes),
        vertices: edge.vertices,
        attrs: {
          line: {
            stroke: color,
            strokeWidth: active || passed ? 2.4 : 1.6,
            targetMarker: { name: 'block', width: 8, height: 6 },
          },
        },
        labels: text
          ? [
              {
                attrs: {
                  label: {
                    text,
                    fill: color,
                    fontSize: 12,
                    cursor: 'pointer',
                    pointerEvents: 'all',
                  },
                  body: {
                    fill: '#fff',
                    stroke: active ? '#aac9f8' : '#d8dee7',
                    rx: 3,
                    ry: 3,
                    cursor: 'pointer',
                  },
                },
                position: { distance: 0.5 },
              },
            ]
          : [],
        tools:
          active && editable ? ['vertices', 'source-arrowhead', 'target-arrowhead'] : undefined,
      });
    });
    graph.resetCells([...cells, ...edges]);
  }, [model, editable, selected, trace, currentNodeId]);
  useEffect(() => {
    // 点击节点库增加节点时扩展视野，手动调整过视角则继续保留。
    if (autoFit.current) fitView.current?.();
  }, [editable, model.nodes.length]);
  return (
    <div className="sm-wf-canvas">
      <div
        ref={host}
        className="sm-wf-graph"
        onDragOver={(event) => {
          if (editable) event.preventDefault();
        }}
        onDrop={(event) => {
          event.preventDefault();
          const kind = event.dataTransfer.getData('application/x-workflow-node') as PaletteType;
          const point = graphRef.current?.clientToLocal(event.clientX, event.clientY);
          if (!point || !palette.includes(kind) || !props.onChange) return;
          const { width, height } = nodeSize(kind);
          const node = createNode(kind, {
            x: Math.round(point.x - width / 2),
            y: Math.round(point.y - height / 2),
          });
          props.onChange({ ...model, nodes: [...model.nodes, node] }, node.id);
        }}
      />
      <div className="sm-wf-viewport">
        <Button
          type="text"
          size="small"
          aria-label="缩小"
          onClick={() => graphRef.current?.zoom(-0.15)}
        >
          −
        </Button>
        <Button type="text" size="small" onClick={() => fitView.current?.()}>
          适应画布
        </Button>
        <Button
          type="text"
          size="small"
          aria-label="放大"
          onClick={() => graphRef.current?.zoom(0.15)}
        >
          ＋
        </Button>
      </div>
    </div>
  );
}
