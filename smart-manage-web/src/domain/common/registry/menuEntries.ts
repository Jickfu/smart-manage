import {
  getFeaturePages,
  getRegisteredPage,
  type PageRegistration,
  type PublishedPage,
} from './componentRegistry';

/** 只判断入口资格。功能归属以注册项显式声明的 featureKey 为准。 */
export function isMenuEntry(page: Pick<PageRegistration, 'pageType' | 'menuEntry'>) {
  return page.menuEntry ?? page.pageType === 'LIST';
}

/** 启动链接、侧栏和快速发起必须服从同一入口约束。 */
export function getMenuPageType(componentKey: string, published?: PublishedPage) {
  const page = getRegisteredPage(componentKey, published);
  if (!page) throw new Error('页面组件“' + componentKey + '”未注册');
  if (!isMenuEntry(page)) throw new Error('“' + page.title + '”不能作为独立菜单打开');
  return page.pageType;
}

export function getMenuEntries(featureKey: string, published?: PublishedPage) {
  return getFeaturePages(featureKey, published)
    .filter(isMenuEntry)
    .map(({ componentKey, title, pageType }) => ({
      componentKey,
      title,
      pageType,
      path: '/' + componentKey,
    }));
}
