// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { App, ConfigProvider } from 'antd';
import { expect, it, onTestFinished, vi } from 'vitest';
import { installJsdomBrowserStubs } from '@/test/jsdomBrowserStubs';
import { ruleColumns } from './ruleOptions';
import RuleExpression from './RuleExpression';

it.each(['d31', 'budget-limit', '9budget', '_9', 'budget_limit'])(
  '中文选项插入属性 %s，替换选区，确认后只传稳定字段及属性标识',
  async (id) => {
    installJsdomBrowserStubs();
    const host = document.createElement('div');
    document.body.append(host);
    const root = createRoot(host);
    onTestFinished(() => {
      act(() => root.unmount());
      host.remove();
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
    });
    const columns = ruleColumns([
      {
        id: 'header',
        key: 'head',
        name: '单据头',
        fields: [
          { id: 'limit', key: 'limit', type: 'DECIMAL', name: '额度' },
          {
            id: 'projectId',
            key: 'project',
            type: 'REFERENCE',
            name: '项目',
            target: 'BILL',
            objectRef: {
              objectKey: 'demo.office.project',
              version: 1,
              properties: [{ id: 'field:' + id, type: 'DECIMAL', name: '预算' }],
            },
          },
        ],
      },
    ]);
    const onChange = vi.fn();
    await act(async () =>
      root.render(
        <ConfigProvider theme={{ zeroRuntime: true, token: { motion: false } }}>
          <App>
            <RuleExpression
              target={columns[0]!}
              columns={columns}
              type="DECIMAL"
              functions={[]}
              value={{ kind: 'FIELD' }}
              onChange={onChange}
            />
          </App>
        </ConfigProvider>,
      ),
    );
    function button(name: string) {
      return [...host.querySelectorAll('button')].find((item) => item.textContent === name)!;
    }
    await act(async () => button('输入表达式').click());
    const input = host.querySelector<HTMLTextAreaElement>('textarea[aria-label="取值表达式"]')!;
    await act(async () => {
      input.focus();
      Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, 'value')!.set!.call(
        input,
        '0',
      );
      input.dispatchEvent(new Event('input', { bubbles: true }));
      input.select();
    });
    await act(async () => {
      host
        .querySelector('[aria-label="插入字段路径"]')!
        .dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
    });
    await act(async () =>
      document.querySelector<HTMLElement>('[title="单据头 / 项目 · project / 预算"]')!.click(),
    );
    expect(input.value).toBe("head.project.field('" + id + "')");
    expect(input.selectionStart).toBe(input.value.length);
    expect(onChange).not.toHaveBeenCalled();
    await act(async () => button('转为结构化取值').click());
    expect(onChange).toHaveBeenCalledWith({
      kind: 'FIELD',
      fieldId: 'projectId',
      property: 'field:' + id,
    });
  },
);
