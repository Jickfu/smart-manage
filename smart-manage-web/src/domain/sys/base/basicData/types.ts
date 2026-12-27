import type { PageForm } from '@/types/api';
import type { ReferenceVO } from '@/domain/sys/base/common/types';

export type BasicDataNumberMode = 'MANUAL' | 'AUTO_LOCKED' | 'AUTO_DEFAULT';

interface TreeNode {
  key: string;
  id: string;
  name: string;
  enabled: boolean;
}

export interface BasicDataDomainNode extends TreeNode {
  type: 'domain';
  children: BasicDataCategoryNode[];
}

export interface BasicDataCategoryNode extends TreeNode {
  type: 'category';
  number: string;
  version: number;
  systemPreset: boolean;
}

export type BasicDataTarget = Pick<BasicDataCategoryNode, 'id' | 'version'>;

export interface BasicDataCategory {
  id: string;
  domainId: string;
  domainName?: string;
  number: string;
  name: string;
  description?: string;
  enabled: boolean;
  systemPreset: boolean;
  version: number;
  numberMode: BasicDataNumberMode;
  numberRuleKey: string;
  numberRuleName: string;
  numberRuleEnabled: boolean;
}

export type BasicDataItemCategory = Pick<
  BasicDataCategory,
  'id' | 'number' | 'name' | 'numberMode'
>;

export interface BasicDataCategorySaveForm {
  id?: string;
  version?: number;
  domainId: string;
  number: string;
  name: string;
  description?: string;
  numberMode: BasicDataNumberMode;
  numberRuleKey: string;
}

export interface BasicDataListForm extends PageForm {
  categoryId?: string;
  keyword?: string;
}

export interface BasicDataListVO {
  id: string;
  categoryId: string;
  categoryName: string;
  parentId?: string;
  number: string;
  name: string;
  description?: string;
  sort: number;
  enabled: boolean;
  systemPreset: boolean;
  level: number;
  numberPath: string;
  namePath: string;
  isLeaf: boolean;
  version: number;
  updateTime?: string;
}

export interface BasicDataItemDetailVO extends Omit<
  BasicDataListVO,
  'categoryId' | 'categoryName' | 'parentId'
> {
  category: ReferenceVO;
  parent?: BasicDataOption;
}

export interface BasicDataOption {
  id: string;
  parentId?: string;
  number: string;
  name: string;
  namePath: string;
  isLeaf: boolean;
}

export interface BasicDataSaveForm {
  id?: string;
  version?: number;
  categoryId: string;
  parentId?: string;
  number?: string;
  name: string;
  description?: string;
  sort: number;
}
