import type { BillDefinition, ObjectKind } from '../billRuntime/types';
import type { BillEvolution } from '../delivery/evolution';

export type Solution = {
  id: string;
  version: number;
  number: string;
  name: string;
  application: string;
  latest?: string | null;
  updateTime: string;
};

export type Release = {
  release: string;
  description?: string | null;
  digest: string;
  createTime: string;
};

export type FlowVersion = { key: string; version: number };
export type Members = {
  bills: string[];
  rules: string[];
  reports: string[];
  prints?: string[];
  flows?: FlowVersion[];
};
export type Directory = {
  homeReports?: string[];
  homeVersion?: number | null;
  owned: boolean;
  digest?: string | null;
  name?: string | null;
  issue?: string | null;
  menus: {
    name: string;
    number: string;
    parent?: string | null;
    objectKey?: string | null;
    permission: string;
    enabled: boolean;
  }[];
};
export type Detail = Solution &
  Members & {
    releases: Release[];
    directory?: Directory;
    /** 上次方案的来源发布版，按资源类型和业务键区分同码成员。 */
    previousVersions: Record<string, number>;
  };
export type Save = Pick<Solution, 'name' | 'application' | 'number'> &
  Members & { id?: string; version?: number; workspaceGroupId?: string };
export type Publish = Pick<Solution, 'id' | 'version'> &
  Pick<Release, 'release' | 'description'> & {
    versions: Record<string, number>;
    directoryDigest?: string;
  };

export type Member = {
  objectKind?: ObjectKind | null;
  references?: string[];
  rules?: string[];
  printPurpose?: 'BILL' | 'REPORT';
  codeKey?: string | null;
  codeVersion?: number | null;
  workflowEnabled?: boolean;
  key: string;
  name: string;
  version: number;
  source?: string | null;
  target?: string | null;
  changed: boolean;
};
export type FlowOption = FlowVersion & { name: string; source: string; rules: string[] };
export type Catalog = {
  bills: Member[];
  rules: Member[];
  reports: Member[];
  prints?: Member[];
  flows: FlowOption[];
  managed?: string[];
};

export type Step = {
  evolution?: BillEvolution | null;
  kind: 'BILL' | 'RULE' | 'REPORT' | 'PRINT' | 'HOME' | 'FLOW';
  objectKind?: ObjectKind | null;
  key: string;
  name: string;
  action: 'CREATE' | 'UPDATE' | 'KEEP' | 'REVIEW';
  sourceVersion: number;
  previousVersion: number;
  version: number;
  changes: string[];
};

type PackageSummary = Pick<Solution, 'number' | 'name' | 'application'> &
  Pick<Release, 'release' | 'digest'> & { items: Step[] };
export type DirectoryPlan = {
  create: boolean;
  activate: boolean;
  evidence: string;
  changes: {
    name: string;
    number: string;
    property: string;
    source?: string | null;
    baseline?: string | null;
    current?: string | null;
    incoming?: string | null;
    result?: string | null;
    decision: string;
  }[];
};
export interface SolutionConflict {
  kind: Step['kind'];
  key: string;
  code:
    | 'DRAFT'
    | 'OWNERSHIP'
    | 'BASELINE'
    | 'RESOURCE'
    | 'PUBLICATION'
    | 'DEPENDENCY'
    | 'NUMBERING';
  sourceVersion?: number | null;
  localVersion?: number | null;
  reason: string;
}

export type Plan = PackageSummary & {
  conflicts?: SolutionConflict[];
  directory?: DirectoryPlan | null;
  planId: string;
  readOnly: boolean;
  impacts: string[];
  lineage: string;
  description?: string | null;
  previous?: string | null;
  issues: string[];
  definitions: BillDefinition[];
};
export type Installed = PackageSummary & { updateTime: string };
export type Run = PackageSummary & {
  requestId: string;
  status: 'SUCCESS' | 'FAILED' | 'UNCHANGED';
  message: string;
  createTime: string;
};
export type Install = {
  content: string;
  planId: string;
  requestId: string;
  createApplication?: boolean;
};
export type ListParams = {
  application?: string;
  pageNum: number;
  pageSize: number;
  keyword?: string;
};
export type View = 'list' | 'installed' | 'history' | 'candidates';
