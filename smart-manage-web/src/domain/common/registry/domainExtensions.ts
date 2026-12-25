import type { ComponentType, LazyExoticComponent, ReactNode } from 'react';
import type { PermissionAction } from '../page/access/access';

export interface DomainViewAction {
  key: string;
  label: string;
  dialog?: boolean;
}

export interface BillHistoryItem {
  instanceId: string;
  state: string;
  createTime: string;
}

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
  /** 历史记录只能经由宿主单据按原单权限读取。 */
  loadHistory?: (id: string) => Promise<BillHistoryItem[]>;
  onSelectHistory?: (action: string, instanceId: string) => void;
  /** 容器在关闭或替换扩展视图前保护未提交内容。 */
  onDirtyChange?: (dirty: boolean) => void;
}

export interface DomainExtensions {
  views: Record<string, LazyExoticComponent<ComponentType<DomainViewProps>>>;
  /** 与视图一起装配的入口声明，宿主只负责选择上下文和权限。 */
  viewActions?: Record<string, readonly DomainViewAction[]>;
}

const views = new Map<string, DomainExtensions['views'][string]>();
const actions = new Map<string, readonly DomainViewAction[]>();

/** 仅装配生成器发现的领域扩展；运行时数据不能指定 import 路径。 */
export function registerDomainExtensions(modules: readonly DomainExtensions[]) {
  for (const module of modules) {
    for (const [key, component] of Object.entries(module.views)) {
      if (views.has(key)) throw new Error(`领域视图重复注册：${key}`);
      views.set(key, component);
      const commands = module.viewActions?.[key];
      if (commands) actions.set(key, commands);
    }
  }
}

export function getDomainView(key: string) {
  return views.get(key);
}

export function getDomainViewActions(key: string) {
  return actions.get(key);
}
