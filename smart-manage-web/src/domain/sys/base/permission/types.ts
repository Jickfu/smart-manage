import type { PageForm } from '@/types/api';
import type { ReferenceVO } from '@/domain/sys/base/common/types';

export interface PermissionListForm extends PageForm {
  keyword?: string;
  appId?: string;
  domainId?: string;
  featureId?: string;
  appLevel?: boolean;
}

export interface PermissionOwnerForm extends PageForm {
  keyword?: string;
  domainId?: string;
  appId?: string;
}

export interface PermissionOwnerVO {
  domainId: string;
  domainName: string;
  appId: string;
  appNumber: string;
  appName: string;
  featureId?: string;
  featureKey?: string;
  featureName?: string;
}

export interface PermissionListVO {
  id: string;
  name: string;
  number: string;
  source: 'SYSTEM' | 'CUSTOM';
  administratorOnly: boolean;
  appId: string;
  appName: string;
  featureId?: string;
  featureKey?: string;
  featureName?: string;
}

export type PermissionListAllVO = PermissionSelectVO;

export interface PermissionDetailVO {
  id: string;
  name: string;
  number: string;
  version: number;
  source: 'SYSTEM' | 'CUSTOM';
  referenced: boolean;
  app: ReferenceVO;
  feature?: ReferenceVO;
  createTime?: string;
  updateTime?: string;
}

export interface PermissionSaveForm {
  id?: string;
  version?: number;
  name: string;
  number: string;
  featureId?: string;
  appId?: string;
}

export interface PermissionSelectForm extends PageForm {
  keyword?: string;
  appId?: string;
  featureId?: string;
  appLevel?: boolean;
}

export interface PermissionSelectVO {
  administratorOnly?: boolean;
  id: string;
  number: string;
  name: string;
  domainId: string;
  domainName: string;
  appId: string;
  appName: string;
  featureId?: string;
  featureKey?: string;
  featureName?: string;
}
