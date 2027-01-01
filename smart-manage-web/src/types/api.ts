/** 后端统一响应体 */
export interface Result<T = unknown> {
  code: number;
  msg: string;
  data: T;
  traceId: string | null;
  /** 成功为 null；失败的默认反馈强度由后端统一定义，不指定 UI 形式。 */
  feedbackLevel: 'WARNING' | 'ERROR' | null;
}

/** 分页数据载荷，依托 Result<T> 返回 */
export interface PageData<T> {
  pageNum: number;
  pageSize: number;
  total: number;
  records: T[];
}

/** 分页入参 */
export interface PageForm {
  pageNum: number;
  pageSize: number;
  filters?: string;
  sortField?: string;
  sortOrder?: 'ASC' | 'DESC';
}

/** 用户信息 */
export interface UserInfoVO {
  administrator: boolean;
  id: string;
  username: string;
  name: string;
  avatar: string;
  avatarAttachmentId?: string;
  themeColor: string;
  number?: string;
  gender?: 'MALE' | 'FEMALE';
  birthday?: string;
  email?: string;
  emailVerifiedAt?: string;
  phone?: string;
  currentOrgId?: string;
  currentOrgName?: string;
  companyName?: string;
  rootOrgName?: string;
  assignments: UserAssignmentVO[];
}

/** 浏览器启动时恢复的服务端登录会话。 */
export interface SessionVO {
  user: UserInfoVO;
  csrfToken: string;
}

export interface UserAssignmentVO {
  id: string;
  org: {
    id: string;
    number: string;
    name: string;
  };
  orgNamePath: string;
  position?: string;
  isOrgLeader: boolean;
  isPrimary: boolean;
}

/** 菜单节点 */
export interface MenuVO {
  id: string;
  number?: string;
  name: string;
  path?: string;
  component?: string;
  /** 仅由已发布的单据入口下发，显示名称与菜单自定义名称分离。 */
  billObjectKey?: string;
  billName?: string;
  reportKey?: string;
  reportName?: string;
  targetType?: 'INTERNAL_PAGE' | 'EXTERNAL_LINK';
  externalUrl?: string;
  externalOpenMode?: 'NEW_TAB' | 'IFRAME';
  icon: string;
  level: number;
  routes: MenuVO[];
}
