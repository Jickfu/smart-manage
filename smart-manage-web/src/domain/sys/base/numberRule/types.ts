import type { PageForm } from '@/types/api';
import type { BasicDataCategory } from '../basicData/types';

export type NumberScopeType = 'GLOBAL' | 'ORG' | 'CATEGORY';
export type NumberResetPeriod = 'NEVER' | 'YEAR' | 'MONTH' | 'DAY';
export type NumberSegmentType = 'FIXED' | 'VARIABLE' | 'DATE' | 'SEQUENCE';
export const basicDataReferenceKey = 'sys/base/basic-data-item.number';

export const numberScopeLabels: Record<NumberScopeType, string> = {
  GLOBAL: '全局',
  ORG: '按组织',
  CATEGORY: '按基础资料分类',
};

export interface NumberRuleSegment {
  sort: number;
  segmentType: NumberSegmentType;
  value?: string;
  format?: string;
  length?: number;
  separator: string;
}

export interface NumberRuleListForm extends PageForm {
  keyword?: string;
  scopeType?: NumberScopeType;
  domainId?: string;
  appId?: string;
  featureId?: string;
  referenceKey?: string;
  enabled?: boolean;
}

export interface NumberRuleVO {
  id: string;
  version: number;
  referenceVersion: number;
  hasCounter: boolean;
  ruleKey: string;
  referenceKey: string;
  referenceName: string;
  featureId: string;
  featureKey: string;
  featureName: string;
  appId: string;
  appName: string;
  domainId: string;
  domainName: string;
  name: string;
  pattern: string;
  scopeType: NumberScopeType;
  resetPeriod: NumberResetPeriod;
  startValue: number;
  enabled: boolean;
  systemPreset: boolean;
  managed: boolean;
  ruleSource?: 'MANAGED' | 'LOCAL' | null;
  defaultRule: boolean;
  usageCount: string;
  segments: NumberRuleSegment[];
  description?: string;
}

export type NumberRuleTarget = Pick<NumberRuleVO, 'id' | 'version'>;
export type NumberRuleDefaultTarget = Pick<NumberRuleVO, 'id' | 'version' | 'referenceVersion'>;

export interface NumberRuleUsage {
  managed: boolean;
  designName?: string | null;
  defaultRule: boolean;
  referenceName: string;
  hasCounter: boolean;
  automaticCount: number;
  manualCount: number;
  categoriesVisible: boolean;
  categories: Pick<BasicDataCategory, 'id' | 'number' | 'name' | 'numberMode' | 'enabled'>[];
}

export interface NumberRuleSaveForm {
  id?: string;
  version?: number;
  ruleKey: string;
  referenceKey: string;
  name: string;
  scopeType: NumberScopeType;
  resetPeriod: NumberResetPeriod;
  startValue: number;
  segments: NumberRuleSegment[];
  description?: string;
}

export interface NumberRuleOption {
  id: string;
  ruleKey: string;
  referenceKey: string;
  name: string;
  scopeType: NumberScopeType;
  pattern: string;
  defaultRule: boolean;
}

export interface NumberVariable {
  key: string;
  name: string;
  segmentType: 'VARIABLE' | 'DATE';
}

export interface NumberReference {
  referenceKey: string;
  name: string;
  featureId: string;
  featureKey: string;
  featureName: string;
  appId: string;
  appName: string;
  domainId: string;
  domainName: string;
  allowedScopes: NumberScopeType[];
  variables: NumberVariable[];
}
