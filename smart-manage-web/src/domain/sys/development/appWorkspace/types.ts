import type { PageForm } from '@/types/api';

export type ObjectKind = 'BILL' | 'MASTER_DATA';

export type WorkspaceKind = 'BILL' | 'RULE' | 'REPORT' | 'FLOW' | 'SOLUTION';

export interface WorkspaceApplication {
  id: string;
  domainId: string;
  managed: boolean;
  enabled: boolean;
  launched: boolean;
  version: number;
  domain: string;
  domainName: string;
  app: string;
  appName: string;
}

export interface WorkspaceGroup {
  id: string;
  number: string;
  name: string;
  parentId: string | null;
  seq: number;
  version: number;
}

export interface SaveGroup extends Omit<WorkspaceGroup, 'id' | 'version'> {
  application: string;
  id?: string;
  version?: number;
}

export interface ResourceKey {
  application: string;
  kind: WorkspaceKind;
  resourceId: string;
}

export interface WorkspaceResource extends ResourceKey {
  objectKind?: ObjectKind;
  name: string;
  number: string;
  groupId?: string;
  status: 'DRAFT' | 'PUBLISHED' | 'CHANGED' | 'CODE';
  publishedVersion?: string;
  updateTime?: string;
  sourceKey?: string;
  sourceVersion?: number;
  targetKey?: string;
  targetVersion?: number;
  businessType?: string;
}

export interface ResourceQuery extends PageForm {
  objectKind?: ObjectKind;
  application: string;
  kind: WorkspaceKind;
  groupId?: string;
  ungrouped?: boolean;
  keyword?: string;
  resourceId?: string;
}

export interface WorkspaceRelation extends WorkspaceResource {
  relation: string;
}

export interface MoveResource extends ResourceKey {
  expectedGroupId: string | null;
  groupId: string | null;
}
