export type MenuTargetType = 'INTERNAL_PAGE' | 'EXTERNAL_LINK';
export type ExternalOpenMode = 'NEW_TAB' | 'IFRAME';

/** 菜单树节点（全量，不分页） */
export interface MenuTreeVO {
  id: string;
  version: number;
  /** 仅为展示命中子页而补入的父分组，不能用于批量命令。 */
  contextOnly: boolean;
  /** 完整子页面数，不受管理列表筛选条件影响。 */
  childCount: number;
  number: string;
  name: string;
  level: number;
  parentId: string;
  appId: string;
  featureId?: string;
  appName: string;
  path?: string;
  component?: string;
  targetType?: MenuTargetType;
  externalUrl?: string;
  externalOpenMode?: ExternalOpenMode;
  sort: number;
  icon: string;
  enabled: boolean;
  children?: MenuTreeVO[];
}

/** 菜单管理树形列表筛选条件。 */
export interface MenuTreeListForm {
  domainId?: string;
  appId?: string;
  featureId?: string;
  keyword?: string;
  filters?: string;
}

export interface MenuCatalogNodeVO {
  type: 'DOMAIN' | 'APPLICATION';
  id: string;
  number: string;
  name: string;
  children: MenuCatalogNodeVO[];
}

/** 菜单详情 */
export interface MenuDetailVO {
  id: string;
  version: number;
  number: string;
  name: string;
  level: number;
  app?: MenuReferenceVO;
  feature?: MenuFeatureVO;
  permission?: MenuReferenceVO;
  path?: string;
  component?: string;
  targetType?: MenuTargetType;
  externalUrl?: string;
  externalOpenMode?: ExternalOpenMode;
  icon: string;
  description: string;
  sort: number;
  enabled: boolean;
  parent?: MenuReferenceVO;
}

export interface MenuReferenceVO {
  id: string;
  number: string;
  name: string;
}

export interface MenuFeatureVO extends MenuReferenceVO {
  featureKey: string;
  billObjectKey?: string;
  billName?: string;
  reportKey?: string;
  reportName?: string;
}

export interface MenuOptionForm {
  pageNum: number;
  pageSize: number;
  keyword?: string;
}

export type MenuCommandTarget = Pick<MenuTreeVO, 'id' | 'version'>;

/** 菜单保存 — ID 均以字符串传递 */
export interface MenuSaveForm {
  id?: string;
  version?: number;
  number?: string;
  name: string;
  level: number;
  parentId?: string;
  appId: string;
  featureId?: string;
  permissionId?: string;
  path?: string;
  component?: string;
  targetType?: MenuTargetType;
  externalUrl?: string;
  externalOpenMode?: ExternalOpenMode;
  icon?: string;
  description?: string;
  sort?: number;
}
