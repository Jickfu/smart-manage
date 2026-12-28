import {
  getRegisteredPage,
  getFeaturePages,
  type PublishedBillPage,
} from '@/domain/common/registry/componentRegistry';
import { isMenuEntry } from '@/domain/common/registry/menuEntries';
import type { MenuTreeVO } from '../menu/types';

export function registeredPages(featureKey: string, bill?: PublishedBillPage) {
  return getFeaturePages(featureKey, bill).map((page) => ({
    componentKey: page.componentKey,
    title: page.title,
    pageType: page.pageType,
    menuEntry: isMenuEntry(page),
  }));
}

function configurationIssue(menu: MenuTreeVO, featureKey: string, bill?: PublishedBillPage) {
  if (menu.targetType === 'EXTERNAL_LINK') {
    return menu.externalUrl && menu.externalOpenMode ? undefined : '外部链接配置不完整';
  }
  if (menu.targetType !== 'INTERNAL_PAGE') return '缺少目标类型';
  const component = menu.component?.trim();
  const page = component && getRegisteredPage(component, bill);
  if (!page) return '页面组件未注册';
  if (page.featureKey !== featureKey) return '页面归属其他功能';
  if (!isMenuEntry(page)) return '页面不能独立打开';
  if (!menu.path?.trim()) return '未配置路径';
  if (bill && menu.path !== '/' + component) return '单据路径与发布信息不一致';
}

/** 菜单树为命中页面补齐父分组，入口数量只统计页面，保留停用入口供排查。 */
export function featureMenus(groups: MenuTreeVO[], featureKey: string, bill?: PublishedBillPage) {
  return groups.flatMap((group) =>
    (group.level === 1 ? [group] : (group.children ?? [])).map((menu) => ({
      id: menu.id,
      name: menu.name,
      groupName: group.level === 1 ? '无分组' : group.name,
      target: menu.targetType === 'EXTERNAL_LINK' ? '外部链接' : menu.component,
      state: !menu.enabled ? '停用' : group.enabled ? '启用' : '分组停用',
      issue: configurationIssue(menu, featureKey, bill),
    })),
  );
}
