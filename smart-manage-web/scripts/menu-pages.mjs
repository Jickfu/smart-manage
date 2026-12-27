import { join } from 'node:path';

export function manifestPath(server, domain) {
  return join(
    server,
    domain === 'sys' ? 'platform' : 'domains/' + domain,
    'src/main/resources/META-INF/smart-manage/menu-pages.json',
  );
}

// 只持久化校验菜单所需的显式注册信息，不包含组件代码或展示文案。
export function describePages(registrations, isMenuEntry) {
  return registrations
    .map(({ featureKey, componentKey, pageType, menuEntry }) => ({
      featureKey,
      componentKey,
      pageType,
      menuEntry: isMenuEntry({ pageType, menuEntry }),
    }))
    .sort((left, right) =>
      left.componentKey < right.componentKey ? -1 : left.componentKey > right.componentKey ? 1 : 0,
    );
}

export function verifyMenuTargets(pages, targets) {
  const byComponent = new Map();
  for (const page of pages) {
    if (byComponent.has(page.componentKey)) throw new Error('重复页面注册 ' + page.componentKey);
    byComponent.set(page.componentKey, page);
  }
  for (const { component, featureKey } of targets) {
    const page = byComponent.get(component);
    if (!page?.menuEntry || page.featureKey !== featureKey) {
      throw new Error('菜单组件不可独立打开或功能不匹配 ' + featureKey + ' → ' + component);
    }
  }
}
