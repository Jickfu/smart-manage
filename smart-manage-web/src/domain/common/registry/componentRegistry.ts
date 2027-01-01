import { lazy, type ComponentType, type LazyExoticComponent } from 'react';
import { validPublishedKey } from './publishedIdentity';
import type { PageComponentProps, PageType } from '@/domain/common/page/types';

export interface PageRegistration {
  featureKey: string;
  componentKey: string;
  title: string;
  pageType: PageType;
  /** 列表默认可独立打开，其他页面必须显式声明，避免误挂需要业务上下文的页面。 */
  menuEntry?: boolean;
  component:
    | ComponentType<PageComponentProps>
    | LazyExoticComponent<ComponentType<PageComponentProps>>;
}

/** 页面组件白名单，由各业务模块的 pageRegistration.ts 显式声明。 */
export const componentRegistry: Record<string, Omit<PageRegistration, 'componentKey'>> = {};

/** 仅随本次已授权菜单打开的页签保存，避免登录切换或撤权后污染静态白名单。 */
export interface PublishedBillPage {
  objectKey: string;
  name: string;
}

export interface PublishedReportPage {
  reportKey: string;
  name: string;
}

export type PublishedPage = PublishedBillPage | PublishedReportPage;

export function publishedPage(source: {
  billObjectKey?: string;
  billName?: string;
  reportKey?: string;
  reportName?: string;
}): PublishedPage | undefined {
  if (source.reportKey != null || source.reportName != null) {
    if (source.billObjectKey != null || source.billName != null) return;
    const { reportKey } = source;
    const name = source.reportName?.trim();
    if (!reportKey || !name || !validPublishedKey(reportKey)) return;
    return { reportKey, name };
  }
  const objectKey = source.billObjectKey;
  const name = source.billName?.trim();
  if (!objectKey || !name || !validPublishedKey(objectKey)) return;
  return { objectKey, name };
}

const reportPage = lazy(() => import('@/domain/sys/development/report/ReportPage'));
const billList = lazy(() => import('@/domain/sys/development/billRuntime/BillListPage'));
const billEdit = lazy(() => import('@/domain/sys/development/billRuntime/BillEditPage'));

export function getRegisteredPage(
  componentKey: string,
  published?: PublishedPage,
): Omit<PageRegistration, 'componentKey'> | undefined {
  if (!published) return componentRegistry[componentKey];
  if ('reportKey' in published) {
    // 仅承认当前发布声明的精确入口，不从报表编码派生任何编辑页或动态导入路径。
    const featureKey = published.reportKey.replaceAll('.', '/');
    if (componentKey !== featureKey || componentRegistry[featureKey]) return;
    return {
      featureKey,
      title: published.name,
      pageType: 'CUSTOM',
      menuEntry: true,
      component: reportPage,
    };
  }
  const bill = published;
  const featureKey = bill.objectKey.replaceAll('.', '/');
  const editKey = featureKey + '/edit';
  if (componentRegistry[featureKey] || componentRegistry[editKey]) return undefined;
  if (componentKey === featureKey) {
    return { featureKey, title: bill.name, pageType: 'LIST', component: billList };
  }
  if (componentKey === editKey) {
    return { featureKey, title: bill.name, pageType: 'EDIT', component: billEdit };
  }
  return undefined;
}

// 管理界面仅枚举当前功能的发布声明，不能据此注册或打开工作台菜单。
export function getFeaturePages(featureKey: string, published?: PublishedPage): PageRegistration[] {
  const keys = published ? [featureKey, featureKey + '/edit'] : Object.keys(componentRegistry);
  return keys.flatMap((componentKey) => {
    const page = getRegisteredPage(componentKey, published);
    return page?.featureKey === featureKey ? [{ componentKey, ...page }] : [];
  });
}

/** 根据页面注册信息生成稳定的默认页签标题，菜单名称不得参与该过程。 */
export function getRegisteredTabTitle(
  componentKey: string,
  expectedPageType?: PageType,
  published?: PublishedPage,
): string {
  const registration = getRegisteredPage(componentKey, published);
  if (!registration) {
    throw new Error(`[registry] 页面组件 "${componentKey}" 未注册。`);
  }
  if (expectedPageType && registration.pageType !== expectedPageType) {
    throw new Error(
      `[registry] 页面 "${componentKey}" 注册为 ${registration.pageType}，不能按 ${expectedPageType} 打开。`,
    );
  }
  return registration.pageType === 'LIST' ? `${registration.title}列表` : registration.title;
}

/**
 * 声明一个业务模块包含的全部页面。
 * 页面组件保持一文件一组件，pageRegistration.ts 只承担模块级清单职责。
 */
export function definePageRegistrations(
  registrations: readonly PageRegistration[],
): readonly PageRegistration[] {
  if (registrations.length === 0) {
    throw new Error('[registry] 页面注册清单不能为空。');
  }
  const moduleKeys = new Set<string>();
  for (const { featureKey, componentKey, title } of registrations) {
    if (moduleKeys.has(componentKey)) {
      throw new Error(`[registry] 模块清单内的 componentKey "${componentKey}" 重复。`);
    }
    if (!title.trim()) {
      throw new Error(`[registry] 页面 "${componentKey}" 的 title 不能为空。`);
    }
    if (!featureKey.trim()) {
      throw new Error(`[registry] 页面 "${componentKey}" 的 featureKey 不能为空。`);
    }
    moduleKeys.add(componentKey);
  }
  return registrations;
}

/** 汇总所有模块清单并写入运行时白名单。 */
export function registerPageRegistrationModules(
  modules: readonly (readonly PageRegistration[])[],
): void {
  if (modules.length === 0) {
    throw new Error('[registry] 未发现页面注册模块。');
  }
  for (const registrations of modules) {
    for (const {
      featureKey,
      componentKey,
      title,
      pageType,
      menuEntry,
      component,
    } of registrations) {
      if (componentRegistry[componentKey]) {
        throw new Error(`[registry] componentKey "${componentKey}" 重复注册。`);
      }
      componentRegistry[componentKey] = {
        featureKey: featureKey.trim(),
        title: title.trim(),
        pageType,
        menuEntry,
        component,
      };
    }
  }
}
