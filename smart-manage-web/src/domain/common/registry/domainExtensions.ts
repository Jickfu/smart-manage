import type { ComponentType, LazyExoticComponent, ReactNode } from 'react';
import type { PermissionAction } from '../page/access/access';

export interface DomainViewProps {
  resourceId?: string;
  context?: Record<string, string>;
  active: boolean;
  onBack?: () => void;
  /** 主体视图可以将调用方的操作和侧栏放入 EditPage，双方无需依赖对方模块。 */
  headerActions?: readonly PermissionAction[];
  sidePanel?: ReactNode;
  /** 业务详情失效时，仅保留调用方允许独立展示的内容，如本人未提交的文字。 */
  unavailableContent?: ReactNode;
  onCompleted?: () => void;
  /** 容器在关闭或替换扩展视图前保护未提交内容。 */
  onDirtyChange?: (dirty: boolean) => void;
}

export interface DomainExtensions {
  views: Record<string, LazyExoticComponent<ComponentType<DomainViewProps>>>;
}

const views = new Map<string, DomainExtensions['views'][string]>();

/** 仅装配生成器发现的领域扩展；运行时数据不能指定 import 路径。 */
export function registerDomainExtensions(modules: readonly DomainExtensions[]) {
  for (const module of modules) {
    for (const [key, component] of Object.entries(module.views)) {
      if (views.has(key)) throw new Error(`领域视图重复注册：${key}`);
      views.set(key, component);
    }
  }
}

export function getDomainView(key: string) {
  return views.get(key);
}
