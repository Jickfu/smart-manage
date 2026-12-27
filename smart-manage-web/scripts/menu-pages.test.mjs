// @vitest-environment node
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { expect, it } from 'vitest';
import { isMenuEntry } from '../src/domain/common/registry/menuEntries';
import { describePages, manifestPath, verifyMenuTargets } from './menu-pages.mjs';
import { selectedDomains } from './selected-domains.mjs';

const modules = import.meta.glob('../src/domain/**/pageRegistration.{ts,tsx}', {
  eager: true,
  import: 'default',
});

it('随各领域交付的菜单清单与实际页面注册同步，变动后请运行 pnpm gen:menu-pages', () => {
  const pages = [];
  for (const domain of selectedDomains()) {
    const entries = Object.entries(modules)
      .filter(
        ([path]) => path.startsWith('../src/domain/' + domain + '/') && !path.includes('/common/'),
      )
      .flatMap(([, rows]) => rows);
    const expected = describePages(entries, isMenuEntry);
    const path = manifestPath(resolve(import.meta.dirname, '../../smart-manage-server'), domain);
    expect(JSON.parse(readFileSync(path, 'utf8'))).toEqual(expected);
    pages.push(...expected);
  }
  verifyMenuTargets(pages, []);
  expect(pages.find((page) => page.componentKey === 'sys/base/password-config')).toMatchObject({
    menuEntry: true,
    pageType: 'EDIT',
  });
  expect(pages.find((page) => page.componentKey === 'sys/base/user/role-assignment')).toMatchObject(
    { menuEntry: false },
  );
});

it('同功能多页面按组件分别校验，拒绝详情、错配、未知和重复注册', () => {
  const entry = { featureKey: 'sys/base/sample', componentKey: 'sys/base/first', menuEntry: true };
  const detail = { ...entry, componentKey: 'sys/base/second', menuEntry: false };
  const target = { featureKey: entry.featureKey, component: entry.componentKey };
  expect(() => verifyMenuTargets([entry, detail], [target])).not.toThrow();
  for (const invalid of [
    { ...target, component: detail.componentKey },
    { ...target, featureKey: 'sys/base/other' },
    { ...target, component: 'missing' },
  ]) {
    expect(() => verifyMenuTargets([entry, detail], [invalid])).toThrow();
  }
  expect(() => verifyMenuTargets([entry, entry], [])).toThrow();
});
