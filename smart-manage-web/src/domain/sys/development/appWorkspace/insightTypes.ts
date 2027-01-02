import type { WorkspaceAccess } from './useWorkspaceAccess';
import type { WorkspaceResource } from './types';
import type { DesignHistory, PhysicalItem } from '../billDesign/versions/types';

export interface InsightScope {
  application: string;
  active: boolean;
  scope: readonly unknown[];
  access: Pick<WorkspaceAccess, 'kinds' | 'inspect' | 'detail' | 'relations' | 'formulas'> & {
    navigation: Pick<WorkspaceAccess['navigation'], 'open'>;
  };
  selected?: WorkspaceResource;
  publish?: (row?: WorkspaceResource) => void;
  locate: (row: WorkspaceResource) => void;
}

export interface WorkspaceExtension {
  kind: 'BILL' | 'RULE';
  key: string;
  name: string;
  category: string;
  provider: string;
  version?: string;
  events: string[];
  parameters: Record<string, string[]>;
  preview?: boolean | null;
}

export interface ExtensionBinding {
  owner: WorkspaceResource;
  version: string;
  key: string;
  id: string;
  event: string;
  position: number;
  enabled: boolean;
  triggerId?: string;
  fields: Record<string, string>;
  diagnostic?: string;
  activity?: { time: string; micros: number | string; success: boolean };
}

export interface WorkspaceExecution {
  executionId: string;
  objectKey: string;
  publishedVersion: number;
  commandKey: string;
  handlerKey: string;
  elapsedMicros: string | number;
  phases: {
    event: string;
    handler: string;
    binding: string;
    calls: number;
    micros: string | number;
    success: boolean;
  }[];
  outcome: 'COMMITTED' | 'ROLLED_BACK';
  reason?: string;
  createTime: string;
  delivery: 'NONE' | 'PENDING' | 'SENDING' | 'SENT' | 'FAILED';
  attempts: number;
  deliveryReason?: string;
}

export interface WorkspaceExtensions {
  executions?: WorkspaceExecution[];
  extensions: WorkspaceExtension[];
  bindings: ExtensionBinding[];
}

export interface ResourceChange {
  type: '新增' | '删除' | '修改' | '移动';
  section: string;
  path: string;
  before?: string;
  after?: string;
}

export interface Impact {
  reverse: boolean;
  path: string[];
  resource?: WorkspaceResource;
  version?: string;
  requiredVersion?: string;
  location: string;
  severity: '阻断' | '复核' | '提示';
  reason: string;
}

export interface Comparison {
  history?: DesignHistory | null;
  physical?: PhysicalItem[] | null;
  versions: string[];
  baseline?: string;
  candidate: string;
  changes: ResourceChange[];
  relations: Impact[];
  plugins: WorkspaceExtensions;
}

export interface Versions {
  baseline?: string;
  candidate?: string;
}

export function versionLabel(value?: string) {
  if (value === 'DRAFT') return '已保存草稿';
  return value ? (value.includes('.') ? value : 'V' + value) : '—';
}
