import { objectKindLabels } from '../billRuntime/masterLabels';
import type { ObjectKind } from '../billRuntime/types';

export type ResourceKind = 'BILL' | 'RULE' | 'REPORT' | 'PRINT' | 'HOME' | 'FLOW';
export type ResourceType = { kind: ResourceKind; objectKind?: ObjectKind | null };
export type DeliveryResource = ResourceType & {
  identity: string;
  key: string;
  name: string;
  version: number;
  changed: boolean;
  missing?: boolean;
};

export function resourceType(item: ResourceType) {
  return item.kind === 'BILL' && item.objectKind === 'MASTER_DATA' ? 'MASTER_DATA' : item.kind;
}

export const resourceLabels = {
  ...objectKindLabels,
  RULE: '转换规则',
  REPORT: '报表',
  PRINT: '打印模板',
  HOME: '应用首页',
  FLOW: '流程',
};

export function resourceName(item: ResourceType) {
  return resourceLabels[resourceType(item)];
}
