import { describe, expect, it } from 'vitest';
import type { MenuVO } from '@/types/api';
import { findMenuEntry, resolveMenuAction } from './menuNavigation';

function menu(overrides: Partial<MenuVO>): MenuVO {
  return {
    id: '1',
    name: '测试菜单',
    icon: '',
    level: 1,
    routes: [],
    ...overrides,
  };
}

describe('resolveMenuAction', () => {
  it('报表入口只允许所属应用的完整发布身份，不能混用单据、保留编码或伪造路径', () => {
    const target = menu({
      targetType: 'INTERNAL_PAGE',
      reportKey: 'demo.test_app.expense_report',
      reportName: '费用统计',
      component: 'demo/test_app/expense_report',
      path: '/demo/test_app/expense_report',
    });
    expect(resolveMenuAction(target, 'test_app')).toMatchObject({
      publishedReport: { reportKey: target.reportKey, name: target.reportName },
    });
    expect(() => resolveMenuAction(target, 'other')).toThrow('报表入口');
    for (const changes of [
      { reportName: '' },
      { billObjectKey: target.reportKey },
      { path: '/other' },
      { level: 0 },
      {
        reportKey: 'demo.test_app.edit',
        component: 'demo/test_app/edit',
        path: '/demo/test_app/edit',
      },
    ]) {
      expect(() => resolveMenuAction({ ...target, ...changes }, 'test_app')).toThrow('报表入口');
    }
  });
  it('发布声明与应用、路径、组件和编码必须一致，禁止将其他入口当成已发布单据', () => {
    const target = menu({
      targetType: 'INTERNAL_PAGE',
      component: 'demo/test_app/travel_request',
      path: '/demo/test_app/travel_request',
      billObjectKey: 'demo.test_app.travel_request',
      billName: '出差申请',
    });
    expect(resolveMenuAction(target, 'test_app')).toEqual({
      type: 'INTERNAL_PAGE',
      componentKey: target.component,
      publishedBill: { objectKey: target.billObjectKey, name: target.billName },
    });
    expect(() => resolveMenuAction(target, 'other')).toThrow('单据入口');
    for (const overrides of [
      { level: 0 },
      { billName: '' },
      { billObjectKey: undefined },
      { component: 'demo/test_app/travel_request/edit' },
      { path: '/other' },
      {
        billObjectKey: 'demo.test_app.edit',
        component: 'demo/test_app/edit',
        path: '/demo/test_app/edit',
      },
    ])
      expect(() => resolveMenuAction({ ...target, ...overrides }, 'test_app')).toThrow('单据入口');
  });

  it('resolves an external link opened in a new browser tab', () => {
    expect(
      resolveMenuAction(
        menu({
          targetType: 'EXTERNAL_LINK',
          externalUrl: 'https://x.com/home',
          externalOpenMode: 'NEW_TAB',
        }),
      ),
    ).toEqual({ type: 'EXTERNAL_NEW_TAB', externalUrl: 'https://x.com/home' });
  });

  it('resolves an external link opened in a workbench iframe', () => {
    expect(
      resolveMenuAction(
        menu({
          targetType: 'EXTERNAL_LINK',
          externalUrl: 'http://internal.example.test',
          externalOpenMode: 'IFRAME',
        }),
      ),
    ).toEqual({
      type: 'EXTERNAL_IFRAME',
      menuId: '1',
      title: '测试菜单',
      externalUrl: 'http://internal.example.test',
    });
  });

  it('rejects an incomplete external link configuration', () => {
    expect(() =>
      resolveMenuAction(menu({ targetType: 'EXTERNAL_LINK', externalOpenMode: 'IFRAME' })),
    ).toThrow('缺少链接地址');
  });

  it('rejects executable external link protocols from untrusted menu data', () => {
    expect(() =>
      resolveMenuAction(
        menu({
          targetType: 'EXTERNAL_LINK',
          externalUrl: 'javascript:alert(1)',
          externalOpenMode: 'NEW_TAB',
        }),
      ),
    ).toThrow('链接地址无效');
  });
});

describe('findMenuEntry', () => {
  it('finds a nested page by its stable menu number', () => {
    const page = menu({ id: '2', number: 'user_list', level: 1 });
    const group = menu({ number: 'base_group', level: 0, routes: [page] });

    expect(findMenuEntry([group], 'user_list')).toBe(page);
  });

  it('does not resolve a group as an openable entry', () => {
    const group = menu({ number: 'base_group', level: 0 });

    expect(findMenuEntry([group], 'base_group')).toBeNull();
  });
});
