// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { ConfigProvider } from 'antd';
import { afterEach, assert, beforeEach, expect, it, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { NodeMessages } from './NodeMessages';
import type { FlowNode } from './types';

let root: Root;
let container: HTMLDivElement;
const update = vi.fn();

beforeEach(() => {
  installJsdomBrowserStubs();
  container = document.createElement('div');
  root = createRoot(container);
});

afterEach(() => {
  act(() => root.unmount());
  vi.clearAllMocks();
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function render(type: FlowNode['type'], disabled = false) {
  const node: FlowNode = {
    id: 'step',
    name: '部门复核',
    type,
    x: 0,
    y: 0,
    enterMessage: '已进入复核',
    leaveMessage: '复核完成',
  };
  act(() =>
    root.render(
      <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
        <NodeMessages
          node={node}
          model={{ schemaVersion: 1, nodes: [node], edges: [] }}
          disabled={disabled}
          update={update}
        />
      </ConfigProvider>,
    ),
  );
  return Array.from(container.querySelectorAll('textarea'));
}

function input(field: HTMLTextAreaElement, text: string) {
  act(() => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(field, text);
    field.dispatchEvent(new Event('input', { bubbles: true }));
  });
}

it('审批和人工节点分别配置进入与离开通知，清空一项不修改另一项', () => {
  const [enter, leave] = render('approval');
  assert(enter && leave, '审批节点应同时显示进入与离开通知');
  expect([enter.value, leave.value]).toEqual(['已进入复核', '复核完成']);
  expect([enter.maxLength, leave.maxLength]).toEqual([2000, 2000]);
  input(enter, '已转交部门负责人\n请等待处理');
  expect(update).toHaveBeenLastCalledWith({ enterMessage: '已转交部门负责人\n请等待处理' });
  input(leave, '  ');
  expect(update.mock.lastCall?.[0]).toStrictEqual({ leaveMessage: undefined });
  const [manualEnter, manualLeave] = render('manual');
  assert(manualEnter && manualLeave, '人工节点应同时显示进入与离开通知');
  input(manualEnter, '');
  expect(update.mock.lastCall?.[0]).toStrictEqual({ enterMessage: undefined });
  input(manualLeave, '资料已补齐');
  expect(update).toHaveBeenLastCalledWith({ leaveMessage: '资料已补齐' });
});

it('只读版本禁止编辑通知，独立消息节点不显示申请人通知配置', () => {
  const fields = render('approval', true);
  expect(fields.map((field) => field.disabled)).toEqual([true, true]);
  expect(render('message')).toHaveLength(0);
  expect(render('gateway')).toHaveLength(0);
});
