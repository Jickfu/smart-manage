import type { ListPageQueryParams } from '../page/list/useListPageQuery';
import type { QueryKey } from '@tanstack/react-query';
import type { ComponentType, LazyExoticComponent, ReactNode } from 'react';
import type { AccessResource, PermissionAction } from '../page/access/access';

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

// 金额、整数和日期沿用表单的文本值，引用仅暴露标识和显示名称。
type BillReference = Readonly<{ id: string; name: string }>;
export type BillFormValue =
  | string
  | boolean
  | null
  | BillReference
  | readonly (string | BillReference)[];
/** 操作和分录事件只暴露定位信息，不暴露表单、请求凭据、附件路径或文件。 */
export interface BillUiAction {
  readonly operation?: string;
  readonly rowIndex?: number;
  readonly targetIndex?: number;
  readonly triggerId?: string;
  readonly fileName?: string;
  readonly fileSize?: number;
}
export interface BillFormChange extends BillUiAction {
  readonly event: string;
  readonly values: Readonly<Record<string, BillFormValue>>;
  readonly changed: readonly string[];
}
export interface BillFormHandler {
  readonly writable: readonly string[];
  /** 每个表单的每个绑定独立创建实例。处理器同步返回按参数名索引的变更。 */
  readonly create: () => (
    change: BillFormChange,
  ) => false | Readonly<Partial<Record<string, BillFormValue>>>;
}

export interface BillListChange extends BillUiAction {
  readonly event: string;
  readonly query?: Readonly<ListPageQueryParams>;
  readonly records: readonly Readonly<
    Record<string, string | readonly string[] | boolean | null>
  >[];
}
export interface BillListHandler {
  readonly create: () => (context: BillListChange) => void | false | ListPageQueryParams;
}

export interface DomainMenu {
  appNumber: string;
  menuNumber: string;
  componentKey: string;
  access: AccessResource<{ list: string; detail: string; save: string }>;
}

export interface DomainExtensions {
  /** 可选领域声明可定位的列表及编辑入口，运行时仍以当前授权菜单为准。 */
  menus?: Record<string, DomainMenu>;
  views: Record<string, LazyExoticComponent<ComponentType<DomainViewProps>>>;
  /** 与视图一起装配的入口声明，宿主只负责选择上下文和权限。 */
  viewActions?: Record<string, readonly DomainViewAction[]>;
  billListHandlers?: Record<string, BillListHandler>;
  billFormHandlers?: Record<string, BillFormHandler>;
  /** 按业务对象声明外部写入后需要刷新的查询，保留代码单据已有的缓存布局。 */
  billQueries?: Record<string, (id: string) => readonly QueryKey[]>;
}

const menus = new Map<string, DomainMenu>();
const views = new Map<string, DomainExtensions['views'][string]>();
const actions = new Map<string, readonly DomainViewAction[]>();
const billListHandlers = new Map<string, BillListHandler>();
const billFormHandlers = new Map<string, BillFormHandler>();
const billQueries = new Map<string, (id: string) => readonly QueryKey[]>();

/** 仅装配生成器发现的领域扩展；运行时数据不能指定 import 路径。 */
export function registerDomainExtensions(modules: readonly DomainExtensions[]) {
  for (const module of modules) {
    for (const [key, menu] of Object.entries(module.menus ?? {})) {
      if (menus.has(key)) throw new Error('领域菜单重复注册：' + key);
      menus.set(key, menu);
    }
    for (const [key, queries] of Object.entries(module.billQueries ?? {})) {
      if (billQueries.has(key)) throw new Error('单据查询重复注册：' + key);
      billQueries.set(key, queries);
    }
    for (const [key, handler] of Object.entries(module.billListHandlers ?? {})) {
      if (billListHandlers.has(key) || billFormHandlers.has(key))
        throw new Error('列表界面插件重复注册：' + key);
      billListHandlers.set(key, Object.freeze({ create: handler.create }));
    }
    for (const [key, handler] of Object.entries(module.billFormHandlers ?? {})) {
      if (billFormHandlers.has(key) || billListHandlers.has(key))
        throw new Error('整单插件重复注册：' + key);
      // 注册表只保留静态声明和工厂，不持有任何表单的运行状态。
      billFormHandlers.set(
        key,
        Object.freeze({
          writable: Object.freeze([...handler.writable]),
          create: handler.create,
        }),
      );
    }
    for (const [key, component] of Object.entries(module.views)) {
      if (views.has(key)) throw new Error(`领域视图重复注册：${key}`);
      views.set(key, component);
      const commands = module.viewActions?.[key];
      if (commands) actions.set(key, commands);
    }
  }
}

export function getDomainMenu(key: string) {
  return menus.get(key);
}

export function getDomainView(key: string) {
  return views.get(key);
}

export function getBillQueries(objectKey: string, id: string) {
  return billQueries.get(objectKey)?.(id);
}

export function getDomainViewActions(key: string) {
  return actions.get(key);
}

export function getBillListHandler(key: string) {
  return billListHandlers.get(key);
}

export function getBillFormHandler(key: string) {
  return billFormHandlers.get(key);
}

// 内置联动也由同一套工厂和绑定分派，不持有表单引用。
registerDomainExtensions([
  {
    views: {},
    billListHandlers: {
      trimKeyword: {
        create:
          () =>
          ({ query }) =>
            query && { ...query, keyword: query.keyword?.trim() },
      },
      requireValue: {
        create:
          () =>
          ({ records }) => {
            if (
              !records.length ||
              records.some(
                ({ source }) =>
                  source == null || source === '' || (Array.isArray(source) && !source.length),
              )
            )
              return false;
          },
      },
    },
    billFormHandlers: {
      requireFormValue: {
        writable: [],
        create:
          () =>
          ({ values: { source } }) =>
            source == null || source === '' || (Array.isArray(source) && !source.length)
              ? false
              : {},
      },
      copyValue: {
        writable: ['target'],
        create:
          () =>
          ({ values }) => ({ target: values.source ?? null }),
      },
      clearValue: { writable: ['target'], create: () => () => ({ target: null }) },
      copyEmpty: {
        writable: ['target'],
        create:
          () =>
          ({ values }) => {
            const { source, target } = values;
            if (
              source != null &&
              source !== '' &&
              (!Array.isArray(source) || source.length > 0) &&
              (target == null || target === '' || (Array.isArray(target) && !target.length))
            )
              return { target: source };
            return {};
          },
      },
    },
  },
]);
