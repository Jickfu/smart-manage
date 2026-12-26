import type { ReferenceVO } from '@/domain/sys/base/common/types';

export type OrgType = 'GROUP' | 'COMPANY' | 'DEPARTMENT';

export interface OrgTreeNode {
  id: string;
  number: string;
  name: string;
  orgType: OrgType;
  enabled: boolean;
  archived: boolean;
  children: OrgTreeNode[];
}

export interface OrgListVO {
  id: string;
  number: string;
  name: string;
  parentId?: string;
  numberPath: string;
  namePath: string;
  orgType: OrgType;
  sort: number;
  enabled: boolean;
  archived: boolean;
  archivedAt?: string;
  description?: string;
  version: number;
}

export interface OrgDetailVO extends Omit<OrgListVO, 'parentId'> {
  parent?: ReferenceVO;
  parentType?: OrgType;
}

export interface OrgOptionVO {
  id: string;
  number: string;
  name: string;
  parentId?: string;
  namePath: string;
}

export interface OrgListForm {
  pageNum: number;
  pageSize: number;
  parentId?: string;
  includeDescendants?: boolean;
  showArchived?: boolean;
  keyword?: string;
}

export interface OrgParentListForm extends OrgListForm {
  excludedId?: string;
  childType?: OrgType;
}

export interface OrgSaveForm {
  id?: string;
  version?: number;
  targetParentVersion?: number;
  number: string;
  name: string;
  parentId?: string;
  orgType: OrgType;
  sort: number;
  description?: string;
}

export type OrgStateAction = 'enable' | 'disable' | 'archive' | 'unarchive';

export interface OrgStateForm {
  items: Array<Pick<OrgListVO, 'id' | 'version'>>;
}

export interface OrgImpactVO {
  structureChanged: boolean;
  items: Array<{
    id: string;
    namePath: string;
    numberPath: string;
    targetNamePath: string;
    targetNumberPath: string;
    targetParentVersion?: number;
  }>;
  descendantCount: number;
  primaryUserCount: number;
  enabledPrimaryUserCount: number;
  secondaryUserCount: number;
  references: Array<{ label: string; count: number }>;
  blockers: string[];
}
