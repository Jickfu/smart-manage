import type { ResourceKind } from '../../delivery/resources';
import type { BillEvolution } from '../../delivery/evolution';

export type ReleaseMode = 'COPY' | 'PUBLISH';
export type PlanStatus = 'DRAFT' | 'CHECKED' | 'SUCCESS' | 'FAILED';
export type Action = 'COPY' | 'SHARE' | 'REPLACE' | 'PUBLISH' | 'REBIND';

type Identity = { kind: ResourceKind; key: string };
export type ReleaseResource = Identity & {
  name: string;
  version: number;
  changed: boolean;
  master: boolean;
  dependencies: string[];
  tables: Record<string, string>;
  entityNames: Record<string, string>;
  details: string[];
};
export type Replacement = { key: string; name: string };
export type ReleaseCatalog = { items: ReleaseResource[]; replacements: Replacement[] };
export type Choice = Identity & {
  action: Action;
  targetKey: string;
  tables: Record<string, string>;
};
type Plan = { application: string; mode: ReleaseMode; target: string; name: string };
export type PlanForm = Plan & { id?: string; version?: number; items: Choice[] };
export type PlanRevision = { id: string; version: number };
type PlanHeader = Plan & PlanRevision & { status: PlanStatus };
export type PlanSummary = PlanHeader & { updateTime: string; count: number };
export type PlanStep = Identity & {
  evolution?: BillEvolution | null;
  name: string;
  previousVersion: number;
  version: number;
  details: string[];
};
export type PlanDetail = PlanHeader & {
  items: Choice[];
  issues: string[];
  steps: PlanStep[];
  message?: string | null;
};
export type ExecutePlan = PlanRevision & { requestId: string };
