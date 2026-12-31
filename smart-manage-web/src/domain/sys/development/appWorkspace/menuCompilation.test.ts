import { describe, expect, it } from 'vitest';
import {
  menuDifferences,
  menuImpact,
  moveMenu,
  peers,
  visibleMenus,
  type MenuItem,
} from './menuCompilation';

function row(number: string, level: number, parentNumber?: string): MenuItem {
  return {
    menu: { id: number, appId: 'office', number, name: number, level },
    parentNumber,
    enabled: true,
  };
}

describe('应用菜单编排', () => {
  const original = [
    row('travel', 1),
    row('expenses', 0),
    row('expense', 1, 'expenses'),
    row('standard', 1, 'expenses'),
  ];
  it('只重排目标同级并保留菜单标识和现有数据', () => {
    const next = moveMenu(original, 'travel', 'expenses', 'expense', true);
    expect(peers(next, 'expenses').map((item) => item.menu.number)).toEqual([
      'expense',
      'travel',
      'standard',
    ]);
    expect(next[0]?.menu.id).toBe('travel');
    expect(peers(original).map((item) => item.menu.number)).toEqual(['expenses', 'travel']);
    expect(menuImpact(original, next, {})).toEqual({
      created: 0,
      modified: 3,
      moved: 1,
      hidden: 0,
      links: 0,
    });
  });
  it('分组不能嵌套也不能拖到页面内', () => {
    expect(moveMenu(original, 'expenses', 'expenses')).toBe(original);
    expect(moveMenu(original, 'expense', 'travel')).toBe(original);
  });
  it('父分组权限和子页目标一同变更时，快速发起按潜在受影响的页面只统计一次', () => {
    const next = original.map((item) =>
      item.menu.number === 'expenses'
        ? { ...item, menu: { ...item.menu, permissionId: '31' } }
        : item.menu.number === 'expense'
          ? { ...item, menu: { ...item.menu, component: 'expense-list' } }
          : item,
    );
    expect(menuImpact(original, next, { travel: 4, expense: 3, standard: 2 })).toMatchObject({
      hidden: 0,
      links: 5,
    });
  });
  it('停用分组不改子页开关，按隐藏的页面汇总快速发起影响', () => {
    const next = original.map((item) =>
      item.menu.number === 'expenses' ? { ...item, enabled: false } : item,
    );
    expect(visibleMenus(next).map((item) => item.menu.number)).toEqual(['travel']);
    expect(peers(next, 'expenses').every((item) => item.enabled)).toBe(true);
    expect(menuImpact(original, next, { travel: 3, expense: 2, standard: 1 })).toEqual({
      created: 0,
      modified: 1,
      moved: 0,
      hidden: 2,
      links: 3,
    });
  });
  it('对照独立的编码，区分修改名称、切换权限、菜单目标和过期草稿缺少的入口', () => {
    const before = row('apply', 1);
    const after = {
      ...before,
      menu: { ...before.menu, name: '出差', permissionId: '32', featureId: '11' },
    };
    expect(menuDifferences([before, row('new', 0)], [after])).toEqual([
      { number: 'apply', name: '出差', summary: '原名称为“apply”，变更权限，变更目标' },
      { number: 'new', name: 'new', summary: '仅在已应用菜单中' },
    ]);
  });
});
